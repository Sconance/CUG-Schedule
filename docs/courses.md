# 手动课程管理

[数据模型](../app/src/main/kotlin/com/sconance/cugschedule/contract/Course.kt) · [测试用例](../app/src/test/kotlin/com/sconance/cugschedule/CourseTest.kt)

在「课程管理」中点击课程查看详情，点击右侧「配色」可单独调整颜色。同一课表内按去除首尾空格后的课程名称分组，教师、教室和教学班不影响配色。

## 表单结构

顶部填写必填的课程名称和可选的授课老师。下方至少保留一组排课，每组独立选择星期、校区、周次、教室和时间。按节次上课时跟随校区作息，选择「自定义时间」时按 24 小时制填写当天起止时间。调课和补课也可独立选择时间模式。点击「添加上课时间」新增一组，移除一组后按整课保存。教室可以留空。空白老师或教室保存为 null。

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

课程按课表和学期分开保存在应用私有目录。Debug 和 Release 分开存储，新课表初始为空。可按上面的示例添加课程，修改教室后重启检查保存结果。
