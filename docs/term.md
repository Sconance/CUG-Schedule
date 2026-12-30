# 学期设置和当前教学周

前端从 state.term 读取当前学期。为空时禁用学期设置。日期使用 java.time.LocalDate，周一开始、周日结束。学期设置按学期 ID 保存在设备上。

## 页面接入

| 控件 | 初始值或显示内容 | 操作 |
| --- | --- | --- |
| 开学日期、总周数 | term.startDate、term.weekCount | 一起提交 `onAction(ScheduleAction.UpdateTerm(date, count))` |
| 当前教学周 | state.currentWeek，可为空 | `onAction(ScheduleAction.SetCurrentWeek(number))` |
| 恢复按开学日计算 | term.calibratedMonday 非空时显示 | `onAction(ScheduleAction.ResetCurrentWeek)` |
| 左右翻周、周次列表 | state.week | `onAction(ScheduleAction.SelectWeek(number))` |
| 今日 | 选中系统日期并回到对应自然周 | `onAction(ScheduleAction.GoToToday)` |

总周数必须是正整数，手动周次范围为 1 到总周数。前端提交前显示校验提示，ViewModel 忽略越界值。课表详情通过 TableEdit.Configure 一次提交日期、总周数、校区和校准设置。点击左上角周次打开选择页，点「修改学期起始周」进入当前学期设置。

## 日期规则

- 开学日所在的自然周算第 1 周。周三开学时，之前的周一、周二不算已开学，下一周周一进入第 2 周。term.firstMonday 用于排布网格，term.startsOn 是生效首日，term.endsOn 是最后一周的周日。
- state.currentWeek 为空且有学期时，比较 state.today 和 term.startsOn，区分未开学和已结束。默认展示今天所在的自然周。浏览第一周之前的日期时，保留 state.week 的实际偏移，标题统一显示「第0周」，下方显示「未开学」。超过学期周数后显示实际周次和「已结课」。
- 校准会把本周周一对齐到指定教学周，重新计算整学期的日期映射，保留原开学日期。周日设为第 7 周，次日即第 8 周。跨季作息继续按映射后的真实上课日期计算。校准也可用于原学期范围之外的日期。
- 修改开学日期或点击恢复会清除校准。只改总周数保留校准，缩短后若今天已超出范围，显示已结束。设置保存后回到跟随模式。
- 应用启动、回到前台、系统日期或时区变化时更新日期。浏览其他周时跨周只更新当前周标记，不抢走正在看的周。点击「今日」会重新跟随系统日期，保留校准。

## 联调示例

开学日期设为 2026-09-07，总周数设为 20。设备日期为 2026-12-29 时应为第 17 周。手动设为第 18 周后，第 18 周的周一是 2026-12-28。翻到第 4 周只改变浏览位置。点击「今日」返回第 18 周，恢复按开学日计算后回到第 17 周。
