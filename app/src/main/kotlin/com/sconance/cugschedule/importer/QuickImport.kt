package com.sconance.cugschedule.importer

import com.sconance.cugschedule.contract.ImportError
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

// Both legacy readers return null when their visible table is absent.
internal val currentPageScript by lazy { "($GRID_SCRIPT) || ($examScript)" }

internal const val QUICK_PAGE = "https://jwgl.cug.edu.cn/jwglxt/schedule/week"
internal enum class QuickKind { COURSES, EXAMS }

internal fun academicPage(raw: String?): Boolean {
    if (schoolHost(raw) != "jwgl.cug.edu.cn") return false
    val path = runCatching { URI(raw).path }.getOrNull() ?: return false
    return path.startsWith("/jwglxt/") &&
        !path.contains("login", ignoreCase = true) && !path.contains("logout", ignoreCase = true)
}

internal fun quickCourseSource(data: JSONObject, year: Int, semester: Int, start:java.time.LocalDate?=null): CugSource {
    require(year in 2000..2100 && semester in 1..2)
    val records = data.optJSONArray("kbList") ?: throw ImportError("教务未返回个人课表")
    if (records.length() == 0 && (data.optJSONArray("sjkList")?.length() ?: 0) == 0) throw ImportError("当前学期暂无课程，原课表已保留")
    val rows = JSONArray()
    fun process(o: JSONObject, practice: Boolean) {
        fun value(k: String) = if (o.isNull(k)) "" else o.optString(k).trim()
        val day = value("xqj")
        val periods = value("jcs").ifBlank { value("jcor") }.removeSuffix("节").trim()
        val weeks = value("zcd").ifBlank { value("qsjsz") }
        val yearField = value("xnm")
        val termField = value("xqm")
        if ((yearField.isNotBlank() && yearField != year.toString()) ||
            (termField.isNotBlank() && termField != (if (semester == 1) "3" else "12")))
            throw ImportError("教务返回的学期不一致，请刷新后重试")
        val name = value("kcmc")
        val unscheduled = day.isBlank() || periods.isBlank() || weeks.isBlank() || (practice && day.toIntOrNull() !in 1..7)
        val row = JSONObject()
            .put("cell", "$day-1").put("name", name)
            .put("time", "(${periods}节)$weeks")
            .put("teacher", value("xm").ifBlank { value("jsxm") })
            .put("room", value("cdmc")).put("campus", value("xqmc"))
            .put("credits", value("xf")).put("code", value("kch"))
            .put("teachingClass", value("jxbmc"))
            .put("assessment", value("khfsmc")).put("notes", value("bz"))
            .put("pending", false)
        if (unscheduled) row.put("pendingWeeks", weeks)
        rows.put(row)
    }
    for (i in 0 until records.length()) process(records.optJSONObject(i) ?: throw ImportError("课表记录格式异常"), false)
    val practice = data.optJSONArray("sjkList") ?: JSONArray()
    for (i in 0 until practice.length()) process(practice.optJSONObject(i) ?: throw ImportError("实践课格式异常"), true)
    val json = JSONObject().put("semester", "$year-$semester").put("rows", rows)

    val encoded = json.toString()
    if (encoded.length > MAX_BYTES) throw ImportError("教务课表数据过大")
    val sites=(0 until rows.length()).mapNotNull {
        val label=rows.getJSONObject(it).optString("campus")
        when {
            "未来城" in label -> com.sconance.cugschedule.contract.Campus.FUTURE_CITY
            "南望山" in label -> com.sconance.cugschedule.contract.Campus.NANWANGSHAN
            else -> null
        }
    }
    return CugSource(encoded, year, semester,start,sites.distinct().singleOrNull())
}

internal fun quickExams(data: JSONObject, year: Int, semester: Int): List<Exam> {
    require(year in 2000..2100 && semester in 1..2)
    val items = data.optJSONArray("items") ?: throw ImportError("教务未返回考试信息")
    if (items.length() == 0) throw ImportError("当前学期暂无考试，原考试表已保留")
    if (items.length() != data.optInt("totalCount", -1)) throw ImportError("考试结果不完整，原数据已保留")
    val rows = JSONArray()
    for (i in 0 until items.length()) {
        val item = items.optJSONObject(i) ?: throw ImportError("考试记录格式异常")
        val row = JSONObject()
        for (key in examFields.keys) row.put(key, if (item.isNull(key)) "" else item.optString(key).trim())
        val acadYear = row.optString("xnmc")
        val acadSemester = row.optString("xqmmc")
        if (acadYear.isNotBlank() && acadYear != "$year-${year+1}") throw ImportError("考试学期与网页显示不一致")
        if (acadSemester.isNotBlank() && acadSemester.replace("第", "").replace("学期", "").replace("一", "1").replace("二", "2").trim() != semester.toString())
            throw ImportError("考试学期与网页显示不一致")
        row.put("xnmc", "$year-${year+1}").put("xqmmc", semester.toString())
        rows.put(row)
    }
    return parseExams(JSONObject().put("pages", 1).put("total", rows.length()).put("rows", rows).toString())
}

// Only inspect the official, already authenticated timetable document, not login forms.
internal const val QUICK_CONTEXT = """
(function() {
  if (location.origin !== 'https://jwgl.cug.edu.cn' || location.pathname !== '/jwglxt/schedule/week') return null;
  const match = (document.body?.innerText || '').match(/(20\d\d)\s*[-—至]\s*20\d\d\s*学年\s*第?\s*([12一二])\s*学期/);
  if (!match) return null;
  const semester = /[1一]/.test(match[2]) ? 1 : 2;
  const resources = performance.getEntriesByType('resource');
  let exam = '';
  for (const entry of resources) {
    try {
      const u = new URL(entry.name);
      if (u.origin === location.origin && /\/kscx_cxXsksxxIndex\.html$/i.test(u.pathname)
          && u.searchParams.get('gnmkdm') === 'N358105' && u.searchParams.get('doType') === 'query') exam = u.pathname;
    } catch (_) {}
  }
  const week=Number(document.getElementById('weekPicker')?.innerText.match(/[0-9]+/)?.[0]);
  const monday=document.getElementById('timetableScroll')?.innerText.match(/周一\s*([0-9]{1,2})\/([0-9]{1,2})/);
  return {year: Number(match[1]), semester, exam, week, month:Number(monday?.[1]),day:Number(monday?.[2])};
})()
"""

// Page-owned async request, keeping the authenticated cookie in WebView. Only return fields
// consumed by the app, never the student/teacher identifiers, raw response or session headers.
internal fun quickRequest(kind: QuickKind, year: Int, semester: Int, examPath: String, key: String): String {
    require(year in 2000..2100 && semester in 1..2)
    val q = JSONObject.quote(key)
    val path = if (kind == QuickKind.COURSES) "/jwglxt/schedule/student-schedule.jsp?gnmkdm=N2151"
        else {
            require(examPath.matches(Regex("/jwglxt/[A-Za-z0-9/_-]+/kscx_cxXsksxxIndex\\.html", RegexOption.IGNORE_CASE)))
            "$examPath?gnmkdm=N358105&doType=query"
        }
    val endpoint = JSONObject.quote(path)
    val mode = JSONObject.quote(if (kind == QuickKind.COURSES) "courses" else "exams")
    val examKeys = JSONArray(examFields.keys).toString()
    val schoolTerm = if (semester == 1) 3 else 12
    return """
(function() {
  if (location.origin !== 'https://jwgl.cug.edu.cn' || location.pathname !== '/jwglxt/schedule/week') return false;
  const key = $q, mode = $mode, path = $endpoint;
  const state = {status:'loading'};
  window[key] = state;
  const controller = new AbortController();
  state.controller = controller;
  const timer = setTimeout(() => controller.abort(), 18000);
  const params = {xnm:'$year', xqm:'$schoolTerm'};
  const allowed = (row, keys) => {
    const result = {};
    for (const k of keys) if (row[k] != null && ['string','number','boolean'].includes(typeof row[k])) result[k] = String(row[k]);
    return result;
  };
  const request = async (fields) => {
    const res = await fetch(path, {method:'POST', credentials:'same-origin', cache:'no-store', redirect:'error',
      headers:{'Accept':'application/json','Content-Type':'application/x-www-form-urlencoded; charset=UTF-8','X-Requested-With':'XMLHttpRequest'},
      body:new URLSearchParams({...params,...fields}),signal:controller.signal});
    if (!res.ok || !((res.headers.get('Content-Type') || '').toLowerCase().includes('application/json'))) throw Error('教务登录失效或查询失败');
    const raw = await res.text();
    if(raw.length > 2097152) throw Error('教务数据过大');
    return JSON.parse(raw);
  };
  (async () => {
    if (mode === 'courses') {
      const data = await request({kzlx:'ck',xsdm:'',kclbdm:'',kclxdm:''});
      if (!Array.isArray(data.kbList) || data.kbList.length + (data.sjkList?.length || 0) > 5000) throw Error('教务课表格式异常');
      const keys = ['kcmc','xm','jsxm','cdmc','xqmc','xqj','jcs','jcor','zcd','qsjsz','kch','jxbmc','xf','khfsmc','bz','xqm','xnm'];
      if (data.sjkList != null && !Array.isArray(data.sjkList)) throw Error('实践课格式异常');
      state.data = {kbList:data.kbList.map(r => allowed(r,keys)),
        sjkList:Array.isArray(data.sjkList) ? data.sjkList.map(r => allowed(r,keys)) : []};
    } else {
      const fields = {kscmdb_id:'',kch:'',kc:'',ksrq:'',kkbm_id:'',_search:'false',
        'queryModel.showCount':'100','queryModel.currentPage':'1','queryModel.sortName':'','queryModel.sortOrder':'asc'};
      const first = await request(fields);
      const total = Number(first.totalCount), pages = Number(first.totalPage);
      if (!Array.isArray(first.items) || !Number.isInteger(total) || total<0 || total>5000 ||
          !Number.isInteger(pages) || pages<0 || pages>50) throw Error('考试返回格式异常');
      if ((pages == 0 && total > 0) || first.items.length > total) throw Error('考试分页不完整');
      const rows = first.items.slice();
      const seen = new Set([JSON.stringify(first.items)]);
      for (let page=2;page<=pages;page++) {
        const next = await request({...fields,'queryModel.currentPage':String(page)});
        if(!Array.isArray(next.items) || Number(next.totalCount)!==total) throw Error('考试分页不完整');
        const signature = JSON.stringify(next.items);
        if (seen.has(signature) || rows.length + next.items.length > total) throw Error('考试分页重复，请重试');
        seen.add(signature);
        rows.push(...next.items);
      }
      if(rows.length!==total) throw Error('考试数量不完整');
      state.data = {items:rows.map(r=>allowed(r,$examKeys)),totalCount:total};
    }
    state.status='ok';
  })().catch(e => {
    state.status='error';
    state.message=controller.signal.aborted ? '查询超时，请重试' :
      e instanceof TypeError ? '网络连接失败，请检查网络或重新登录' :
      e instanceof SyntaxError ? '教务数据格式异常' : e.message;
  })
      .finally(() => clearTimeout(timer));
  return true;
})()
"""
}
