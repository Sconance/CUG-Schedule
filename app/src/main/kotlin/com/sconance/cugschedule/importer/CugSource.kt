package com.sconance.cugschedule.importer

import com.sconance.cugschedule.contract.*
import org.json.JSONObject
import java.time.DayOfWeek

const val CUG_PORTAL = "https://i.cug.edu.cn/"

// Return only the visible timetable fields. Never read forms, headers or cookies.
internal const val GRID_SCRIPT = """
(function collect(doc, depth) {
  if (!doc || depth > 3 || doc.location.origin !== 'https://jwgl.cug.edu.cn') return null;
  const grid = Array.from(doc.querySelectorAll('table[id^="kbgrid_table"]')).find(t=>t.getClientRects().length);
  if (!grid) {
    for (const frame of doc.querySelectorAll('iframe')) {
      if (!frame.getClientRects().length) continue;
      try { const result = collect(frame.contentDocument, depth+1); if(result) return result; } catch(e) {}
    }
    return null;
  }
  const rows = [];
  for (const b of grid.querySelectorAll('td[id] .timetable_con')) {
    if (!b.getClientRects().length) continue;
    const field = k => {
      const s = Array.from(b.querySelectorAll('[title]')).find(e=>e.title.trim()===k);
      return s && s.closest('p') ? s.closest('p').textContent.trim() : '';
    };
    const detail = (...labels) => {
      for (const p of b.querySelectorAll('p')) {
        if (!p.getClientRects().length) continue;
        const text = p.innerText.trim();
        const tags = [p, ...p.querySelectorAll('[title]')].map(el =>
          (el.getAttribute('title') || '').replace(/[：:\s]+$/g,''));
        for (const label of labels) {
          const prefix = new RegExp('^' + label + '\\s*[:：]\\s*');
          if (tags.includes(label) || prefix.test(text)) {
            const value = text.replace(prefix,'').trim();
            if (value && value !== label) return value;
          }
        }
      }
      return '';
    };
    const title = b.querySelector('.title');
    const font = b.querySelector('.title font') || title || b;
    const style = doc.defaultView.getComputedStyle(font);
    rows.push({cell:b.closest('td').id, name:title?title.textContent.trim():'',
      time:field('节/周'), teacher:field('教师'), room:field('上课地点'), campus:field('上课校区') || field('校区'),
      credits:detail('学分','课程学分'), code:detail('课程代码','课程编号','课程号'),
      teachingClass:detail('教学班名称','教学班','教学班号'),
      assessment:detail('考核方式','考试方式','考核类型','考核形式'),
      notes:detail('备注','课程备注','教学班备注','上课备注'),
      pending:style.color==='rgb(255, 0, 0)' || style.fontStyle==='italic'});
  }
  const heading = (grid.parentElement?.innerText || '').slice(0,350);
  const term = heading.match(/(20\d\d)\s*[-—至]\s*20\d\d\s*学年\s*第?\s*([12一二])\s*学期/);
  return {semester:term ? term[1]+'-'+term[2] : '',rows:rows, other:/其[它他]课程[：:]\s*\S/.test(grid.innerText)};
})(document, 0)
"""

private val hours = Regex("""\((\d{1,2})(?:-(\d{1,2}))?节\)(.+)""")
private val segment = Regex("""第?(\d{1,3})(?:-(\d{1,3}))?周?(?:\(([单双])周?\))?""")

class CugSource(private val json: String, val year: Int? = null, val semester: Int? = null, val suggestedStart:java.time.LocalDate?=null, val suggestedCampus:Campus?=null) : ScheduleSource {
    override fun parse(table: Timetable): ParsedSchedule {
        if (json.length > MAX_BYTES) throw ImportError("课表过大")
        val grid = JSONObject(json)
        val school=grid.optString("semester").replace('一','1').replace('二','2')
        val start=table.term.startDate
        val year=if(start.monthValue>=8) start.year else start.year-1
        val half=if(start.monthValue in 2..7) 2 else 1
        if(school.matches(Regex("20[0-9]{2}-[12]")) && school!="$year-$half")
            throw ImportError("教务学期与目标课表不一致，请核对教务查询结果和开学日期，或新建课表导入")
        val rows = grid.getJSONArray("rows")
        if (rows.length() == 0) throw ImportError("请查询目标学期并切换到表格视图")
        val lessons = mutableListOf<ImportedLesson>()
        val pending = mutableListOf<CourseDraft>()
        var complete = true
        var budget = 50000
        val warnings = linkedSetOf<String>()
        if (grid.optBoolean("other")) warnings.add("页面底部的其它课程未排定节次，未写入周课表")
        for (i in 0 until rows.length()) {
            val row = rows.getJSONObject(i)
            val name = row.optString("name").trim().removePrefix("【调】").trim().trimEnd('*', '＊').trim()
            if (row.optBoolean("pending")) {
                complete = false
                warnings.add("$name 待筛选，已跳过")
                continue
            }
            try {
                require(name.isNotEmpty())
                fun value(key: String) = if (row.isNull(key)) "" else row.optString(key).trim()
                val info = CourseInfo(value("credits").removeSuffix("学分").trim().replace('．', '.'),
                    value("code"), value("teachingClass"), value("assessment"), value("notes")).let {
                    if (it.validCredits) it else {
                        warnings.add("$name 学分格式无法识别，已留空")
                        it.copy(credits = "")
                    }
                }
                if (row.has("pendingWeeks")) {
                    pending.add(CourseDraft(name, emptyList(), value("teacher").ifBlank { null }, info.normalized(), value("pendingWeeks")))
                    continue
                }
                val day = DayOfWeek.of(row.getString("cell").substringBefore('-').toInt())
                val raw = row.getString("time").replace(Regex("""[\s\u00a0]"""), "")
                    .replace('（','(').replace('）',')').replace('，',',').replace('、',',')
                val (from, to, ranges) = hours.matchEntire(raw)!!.destructured
                val first = from.toInt()
                val last = to.ifEmpty { from }.toInt()
                val weeks = sortedSetOf<Int>()
                for (part in ranges.split(',')) {
                    val (a, b, flag) = segment.matchEntire(part)!!.destructured
                    val range = a.toInt()..b.ifEmpty { a }.toInt()
                    require(range.first > 0 && !range.isEmpty())
                    budget -= range.last - range.first + 1
                    if (budget < 0) throw ImportError("周次范围过大")
                    weeks.addAll(range.teachingWeeks(when (flag) {
                        "单" -> WeekPattern.ODD
                        "双" -> WeekPattern.EVEN
                        else -> WeekPattern.ALL
                    }))
                }
                require(weeks.isNotEmpty())
                val location = row.optString("room").trim()
                val hint = (row.optString("campus") + " " + location).replace(Regex("""[\s\u00a0]"""), "")
                val campus = when {
                    "未来城" in hint && "南望山" in hint -> {
                        warnings.add("$name 校区信息不一致，暂跟随课表，请手动核对")
                        null
                    }
                    "未来城" in hint -> Campus.FUTURE_CITY
                    "南望山" in hint -> Campus.NANWANGSHAN
                    else -> null
                }
                val room = location.removePrefix("未来城校区").removePrefix("南望山校区").trim()
                for (week in weeks) {
                    val date = table.term.firstMonday.plusWeeks(week - 1L).with(day)
                    if (table.term.weekOn(date) != week) {
                        complete = false
                        warnings.add("$name 部分日期不在目标学期，已跳过")
                        continue
                    }
                    lessons.add(ImportedLesson(name, row.optString("teacher"), LessonSlot(date, first, last, room, campus), info))
                }
            } catch (e: ImportError) {
                throw e
            } catch (_: Exception) {
                complete = false
                warnings.add("第 " + (i + 1) + " 个课程块未识别，请核对 $name")
            }
            if (lessons.size > MAX_ROWS) throw ImportError("课程过多，请检查查询结果")
        }
        return ParsedSchedule(lessons, warnings.toList(), complete, pending.distinct())
    }
}
