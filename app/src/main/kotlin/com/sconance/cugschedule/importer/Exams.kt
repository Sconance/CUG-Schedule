package com.sconance.cugschedule.importer

import com.sconance.cugschedule.contract.ImportError
import java.time.LocalDate
import java.time.LocalTime
import org.json.JSONArray
import org.json.JSONObject

internal val examFields = linkedMapOf(
    "xnmc" to "学年", "xqmmc" to "学期", "kcmc" to "课程名称", "kssj" to "考试时间",
    "cdmc" to "考试地点", "cdxqmc" to "考试校区", "zwh" to "考试座号", "kch" to "课程代码",
    "cxbj" to "重修标记", "ksmc" to "考试名称", "ksbz" to "备注", "jxbmc" to "教学班名称",
    "kkxy" to "开课学院", "jxbzc" to "教学班组成", "xqmc" to "校区", "ksfs" to "考试方式", "cdjc" to "场地简称"
)

internal val examScript = """
(function collect(doc, depth) {
  if (!doc || depth > 3 || doc.location.origin !== 'https://jwgl.cug.edu.cn') return null;
  const grid = doc.querySelector('table#tabGrid');
  if (grid && grid.getClientRects().length && doc.getElementById('tabGrid_kssj')) {
    const keys = ${JSONArray(examFields.keys)};
    const rows = [];
    for (const tr of grid.rows) {
      if (!tr.getClientRects().length || !tr.innerText.trim()) continue;
      const row = {};
      for (const cell of tr.cells) {
        const key = (cell.getAttribute('aria-describedby') || '').replace(/^tabGrid_/, '');
        if (keys.includes(key)) row[key] = cell.innerText.trim();
      }
      rows.push(row);
    }
    const pager = doc.getElementById('next_pager');
    const pages = pager && pager.parentElement.innerText.match(/共\s*(\d+)\s*页/);
    const total = doc.body.innerText.match(/共\s*(\d+)\s*条/);
    return {rows, pages:pages ? +pages[1] : -1, total:total ? +total[1] : -1};
  }
  for (const frame of doc.querySelectorAll('iframe')) {
    if (!frame.getClientRects().length) continue;
    try { const data = collect(frame.contentDocument, depth+1); if (data) return data; } catch(e) {}
  }
  return null;
})(document,0)
"""

data class Exam(val fields: Map<String, String>) : java.io.Serializable {
    @Transient private var parsed: TimedExam? = null
    @Transient @Volatile private var resolved = false
    internal fun timing(): TimedExam? {
        if (!resolved) {
            parsed = parseTiming()
            resolved = true
        }
        return parsed
    }
    val name get() = fields.getValue("kcmc")
    val time get() = fields.getValue("kssj")
    val term get() = "${fields["xnmc"]} 学年第 ${fields["xqmmc"]} 学期"
}

internal fun parseExams(json: String): List<Exam> {
    if (json.length > MAX_BYTES) throw ImportError("考试数据过大")
    val data = JSONObject(json)
    val rows = data.getJSONArray("rows")
    if (rows.length() == 0) throw ImportError("请先查询考试安排")
    if (data.optInt("pages") != 1 || data.optInt("total") != rows.length())
        throw ImportError("未显示全部考试，请调大每页条数并等待查询完成")
    val result = List(rows.length()) { i ->
        val row = rows.getJSONObject(i)
        if (!examFields.keys.all { row.has(it) }) throw ImportError("考试表格列不全，请检查页面")
        val exam = Exam(examFields.keys.associateWith { row.getString(it).trim() })
        if (exam.name.isBlank() || exam.fields["xnmc"].isNullOrBlank() || exam.fields["xqmmc"].isNullOrBlank())
            throw ImportError("考试信息不完整，请重新查询")
        exam
    }
    if (result.any { it.term != result.first().term }) throw ImportError("请一次只查询一个学期")
    return result.distinct().sortedBy { it.time.ifBlank { "待定" } }
}

internal fun encodeExams(exams: List<Exam>) = JSONObject().put("pages", 1).put("total", exams.size)
    .put("rows", JSONArray(exams.map { JSONObject(it.fields) })).toString()


private val range = Regex("""(\d{4}-\d\d-\d\d)\s*[(（]?\s*(\d{1,2}):(\d\d)\s*[-~～至—–]\s*(\d{1,2}):(\d\d)\s*[)）]?""")

internal data class TimedExam(val exam: Exam, val date: LocalDate, val start: LocalTime, val end: LocalTime)

internal fun Exam.timed(): TimedExam? = timing()

private fun Exam.parseTiming(): TimedExam? {
    val (date, h, m, eh, em) = range.matchEntire(time.trim())?.destructured ?: return null
    return runCatching {
        TimedExam(this, LocalDate.parse(date), LocalTime.of(h.toInt(), m.toInt()),
            LocalTime.of(eh.toInt(), em.toInt())).takeIf { it.start < it.end }
    }.getOrNull()
}
