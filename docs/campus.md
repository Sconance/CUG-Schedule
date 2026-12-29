# 校区作息与换季周

## 接入

校区跟随课表保存。每张表有独立学期，使用 Term.timetableId 定位课表。未设置时暂用南望山。应用使用 SharedPreferences 保存校区，单测无参数构造的数据源只保存在内存中。

在学期加载完成后开放校区选择。当前值从 WeekContent.Ready.schedule.campus 读取。选择后发送下列事件之一，ViewModel 保留当前周并重新读取数据。

```kotlin
onAction(ScheduleAction.SelectCampus(Campus.NANWANGSHAN))
// 或者
onAction(ScheduleAction.SelectCampus(Campus.FUTURE_CITY))
```

Campus 和 BellSchedule 位于 contract 包。选择器只列两个校区，季节由日期决定。系统日期、时间、时区变化和应用回到前台时刷新 state.today。使用设备本地日期。晚间跨零点时更新今日标记，不强行跳离用户正在浏览的周。

## 周视图

固定节次行高，左侧只保留一列时间。南望山作息调整当天，日期与「夏」或「冬」在同一格上下轮换。点击日期只改变时间轴，课程卡片上的时间始终来自上课当天。

```kotlin
// week 为 WeekContent.Ready.schedule。selectedDate 初始为 null，换周时清空。
val axis = week.axisDate(selectedDate ?: state.today)
val slots = week.periodsOn(axis)
val change = week.campus.changeOn(axis)
val dailySchedules = week.days
// 每张课程卡片按自己的日期计算
val time = week.timeOf(lesson)
```

- 周内未点选日期时优先今天，查看其他周默认周一。days 按周一到周日排序，值为 SUMMER、WINTER 或 YEAR_ROUND。
- week.periods 为兼容原接口保留的周一节次表，仅可用于计算行数。课卡、详情和未来提醒统一用 timeOf。返回 null 表示不属于本周或节次不合法。未来城第 11、12 节切到南望山后应提示节次不适用，保留课程并提示修改，不能偷偷移到第 10 节。
- 联调跳到示例第 4 周（2026-09-28 至 10-04）。南望山周三第 5 节 14:30，周四 14:00。切到未来城，整周第 5 节均为 14:00，隐藏换季提示。重启后检查校区是否保留。日期示例不代表节假日实际排课。

## 预设依据

依据[学校夏季通知](https://sft.cug.edu.cn/info/1051/10819.htm)、[国庆作息通知](https://zyxy.cug.edu.cn/info/1059/8063.htm)和[未来城冬季节次](https://bksy.cug.edu.cn/info/1510/2162.htm)，将历年日期作为每年重复的预设。南望山校区自 [5 月 1 日](https://lsgxy.cug.edu.cn/info/1028/4936.htm)和 [10 月 1 日](https://au.cug.edu.cn/info/1096/15864.htm)起调整作息时间。未来城全年使用同一套时间。每节 45 分钟。学校若调整日期或节次，需更新 CampusSchedule.kt，当前不在线抓取通知。
