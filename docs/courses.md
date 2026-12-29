# 手动课程管理

[数据模型](../app/src/main/kotlin/com/sconance/cugschedule/contract/Course.kt) · [测试用例](../app/src/test/kotlin/com/sconance/cugschedule/CourseTest.kt)

## 表单结构

顶部填写必填的课程名称和可选的授课老师。下方至少保留一组排课，每组独立选择星期、开始节、结束节、周次和教室。点击「添加上课时间」新增一组，移除一组后按整课保存。教室可以留空。空白老师或教室保存为 null。

从 WeekContent.Ready.schedule 取得 week。week.lessons 用来绘制本周课表，week.courses 包含该学期全部课程，即使本周没有课也能编辑。打开课程卡片时，用 `week.courses.find { it.id == lesson.courseId }` 回填完整的 details。请复制表单数据再编辑，直接改动原列表会影响取消操作。

## 新增示例

下面的课程周一单双周使用不同教室，另有三次周五实验。示例假定学期至少有 16 周，周一开学。

```kotlin
import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.presentation.ScheduleAction
import java.time.DayOfWeek.*

fun addExample(onAction: (ScheduleAction) -> Unit) {
    val draft = CourseDraft(
        name = "地图学",
        teacher = "李老师",
        meetings = listOf(
            Meeting(MONDAY, 5, 6, (1..16).teachingWeeks(WeekPattern.ODD), "A101"),
            Meeting(MONDAY, 5, 6, (1..16).teachingWeeks(WeekPattern.EVEN), "B202"),
            Meeting(FRIDAY, 7, 8, setOf(3, 6, 9), "实验室")
        )
    )
    onAction(ScheduleAction.EditCourse(CourseEdit.Add(draft)))
}
```

每周使用 `(1..16).teachingWeeks()`。单双周按教学周编号判断，例如从第 2 周开始选单周，首次为第 3 周。所有快捷选择最终都保存成具体周次集合，用户可以继续勾选或取消个别周。延长学期不会自动扩展原选择。

## 编辑与删除

```kotlin
// 更新时传回全部排课。省略的组会被移除。
onAction(ScheduleAction.EditCourse(CourseEdit.Update(course.id, editedDraft)))

// 另一个按钮，确认删除整门课及其全部周次后才调用。
onAction(ScheduleAction.EditCourse(CourseEdit.Delete(course.id)))
```

课程 ID 由后端分配，更新后保持不变。同名课程可共存。删除一组时间用 Update，删除整门用 Delete。临时取消或移动一次课请使用[单次变更接口](adjustments.md)，保留撤销能力。不同课程撞课会同时保留。

## 保存反馈

观察 state.courseResult。打开表单前清理旧结果。Saving 时禁用重复提交、校区和学期设置。Saved(id) 时关闭表单，当前浏览周自动刷新。Failed 时保留输入，按下表提示。消费结果后发送 `onAction(ScheduleAction.ClearCourseResult)`。用 LaunchedEffect 处理一次性反馈。

| issue | 建议提示 |
| --- | --- |
| NAME | 请填写课程名称 |
| NO_MEETINGS | 请添加至少一组上课时间 |
| PERIODS | 检查起止顺序，南望山限第 1–10 节，未来城限第 1–12 节 |
| WEEKS | 至少选一周，且不能超过学期总周数 |
| BEFORE_START | 第 1 周的该日期早于开学日，请取消该周 |
| OVERLAP | 这组时间和本课程前面的排课重叠，请检查星期、周次和节次 |
| NOT_FOUND | 课程已不存在，请重新打开列表 |
| STORAGE | 无法读写本地课程，请检查设备存储后重试 |

meetingIndex 从 0 开始，非空时可定位到对应组。切换校区或缩短学期不会删除旧规则。编辑这类课程时显示原值并提示用户修正越界项，避免表单静默丢弃排课。

## 本地联调

课程按课表和学期分开保存在应用私有目录。Debug 首次提供三门可编辑样例，删除后不会自动补回。Release 初始为空，两者课程文件独立。未接入云端同步。用示例检查第 3 周有两次课、第 4 周只有 B202、第 6 周含实验。再修改教室、重启、检查保存结果，最后删除并确认所有周次均已移除。
