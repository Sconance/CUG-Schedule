# 单次调课、停课和补课

沿用 [课程管理](courses.md) 的 ScheduleAction.EditCourse 和 state.courseResult。课卡操作使用 Lesson.courseId 和 Lesson.occurrenceId，后者是整次课的标识，改期后不变。不要通过课程名称、列表序号或目标日期查找原课。

## 操作

以下为独立操作示例，每次只发送用户选中的一个事件。数据类位于 com.sconance.cugschedule.contract。

```kotlin
// 调课表单以当前课卡的日期、节次和教室为初始值，只改教室时保留其余字段。
val slot = lesson.slot().copy(room = "公教 2-402")
onAction(ScheduleAction.EditCourse(CourseEdit.Move(lesson.courseId, lesson.occurrenceId, slot)))

// 跨周改期，date 是用户选择的 LocalDate，节次包含首尾。
val target = LessonSlot(date, 5, 6, "实验楼 301")
onAction(ScheduleAction.EditCourse(CourseEdit.Move(lesson.courseId, lesson.occurrenceId, target)))

// 停掉本次课
onAction(ScheduleAction.EditCourse(CourseEdit.Cancel(lesson.courseId, lesson.occurrenceId)))

// 为现有课程单独加一次课，原课不动。course 从 week.courses 选择。
onAction(ScheduleAction.EditCourse(CourseEdit.Extra(course.id, target)))

// 在变更列表中撤销，包括已停课、没有可点击课卡的情况。
onAction(ScheduleAction.EditCourse(CourseEdit.Undo(record.course.id, record.change.occurrenceId)))
```

## 显示与撤销

- week.lessons 已是变更后的最终课表。不要在 UI 二次删除或补入。时间使用 week.timeOf(lesson)，按目标日期匹配冬夏作息。
- week.weekChanges 返回与本周相关的记录。跨周调动在两周都可见，同周只列一次。全部记录用 `week.courses.flatMap { it.records(week.term) }` 获取。保留独立的变更入口，空周也需要能打开。
- record.original 表示原排课，record.change.target 表示新安排。按 change.kind 显示 MOVED（原安排 → 新安排）、CANCELLED（原安排已停课）、EXTRA（补课）。以 occurrenceId 关联课卡。
- 同一次课反复改期只保留最后结果，撤销直接恢复常规排课。对已停的课发送 Move 可以安排新的时间。独立补课与停课互不绑定，撤销补课只移除补课；对补课使用 Cancel 也会移除补课。希望一次撤销恢复原课时应使用 Move。
- 原课绑定教学周、星期和起始节次，目标日期固定。调整学期后按新校历展开原课，学期外的目标不会进入周视图，仍可在全部记录撤销。整门课删除时一并移除变更。

## 校验与联调

目标日期可在学期内跨周选择，不要求属于原排课的周次。OUTSIDE_TERM 表示日期不在学期内，PERIODS 表示节次错误。OVERLAP 表示与同一门课的另一时段重叠，撤销时若原位置已被同课占用，请先移走占用项。不同课程撞课可并存。ACTIVE_CHANGE 表示修改常规排课将导致变更失去来源，需要先撤销相关记录。NOT_FOUND 表示目标已不存在。失败保留输入，成功后刷新正在浏览的周。

新建 2026-09-07 开学的南望山课表，添加数学和实验课后，将第 1 周周一的数学调至 2026-10-01 第 5–6 节。第 1 周保留实验课，第 3 周数学不变，第 4 周南望山按冬季 14:00 开课。撤销后检查两周的课卡和变更记录。
