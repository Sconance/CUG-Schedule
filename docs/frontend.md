# CUG-Schedule 前端开发指南

第一次开发只需打开 [ScheduleScreen.kt](../app/src/main/kotlin/com/sconance/cugschedule/ui/ScheduleScreen.kt)。页面已采用七列周视图。左右滑动切周，点击日期切换时间轴，点击色块查看教师和教室。重叠课程合并为一个入口，详情列出全部课程。「课表右上角 ⋮ → 导入与同步」集中展示教务课表、教务考试与 ICS 三个入口。

## 1. 跑起来

```powershell
git clone https://github.com/Sconance/CUG-Schedule.git
cd CUG-Schedule
git switch -c feature/week-ui
```

已有本地仓库的同学先切回 main，执行 `git pull --ff-only` 后再创建分支。用 Android Studio 打开包含 settings.gradle.kts 的根目录。Gradle JDK 选 21，SDK Manager 安装 Android SDK Platform 37.1 和 Build Tools 36.0.0。首次同步需要联网下载依赖。运行 app，设备最低 Android 8.0。

初次进入按设备日期定位。点击「今日」回到本周并选中当天。

## 2. 谁维护哪些文件

| 文件 | 职责 |
| --- | --- |
| [ui/ScheduleScreen.kt](../app/src/main/kotlin/com/sconance/cugschedule/ui/ScheduleScreen.kt) | 前端维护布局、手势、主题、课程详情弹窗和无障碍描述 |
| [presentation/ScheduleViewModel.kt](../app/src/main/kotlin/com/sconance/cugschedule/presentation/ScheduleViewModel.kt) | 业务侧维护状态、事件处理、请求取消及重试 |
| [contract/ScheduleContract.kt](../app/src/main/kotlin/com/sconance/cugschedule/contract/ScheduleContract.kt) | 双方共用的数据结构及读取接口，改字段前先对齐 |
| [data/DemoScheduleRepository.kt](../app/src/main/kotlin/com/sconance/cugschedule/data/DemoScheduleRepository.kt) | 业务侧读取本地课程，按周展开排课 |
| [MainActivity.kt](../app/src/main/kotlin/com/sconance/cugschedule/MainActivity.kt) | 组装数据源、ViewModel 和页面，按生命周期收集状态 |

页面通过 Kotlin 接口读取课表，由 ScheduleViewModel 处理用户事件。

## 3. 页面怎样读写状态

```kotlin
@Composable
fun ScheduleScreen(state: ScheduleUiState, onAction: (ScheduleAction) -> Unit)
```

页面只读 state。弹窗是否展开、当前选中的 occurrenceId 等临时交互可用 rememberSaveable 保存。周次以 state.week 为准，避免组件内部另存一份。只在点击、滑动结束等事件中调用 onAction，避免在重组时重复触发。

| 用户操作 | 回调 | 结果 |
| --- | --- | --- |
| 选择学期 | `onAction(ScheduleAction.SelectTerm(term.id))` | 按今天定位该学期 |
| 点击下一周 | `onAction(ScheduleAction.SelectWeek(state.week + 1))` | 可浏览开学前及结课后的自然周 |
| 点击日期 | `onAction(ScheduleAction.PickDate(date))` | state.pickedDate 记录实际日期。切周或离开页面时保留，切表或点击「今日」时清空 |
| 跳到第 8 周 | `onAction(ScheduleAction.SelectWeek(8))` | 参数是目标周号 |
| 加载失败后重试 | `onAction(ScheduleAction.Retry)` | 重试当前选择，未取得学期时重新加载学期列表 |

`state.terms` 是学期列表，`state.term` 是当前学期，可为空。首屏打开默认课表，按设备日期定位当前周。每张表独立设置学期，详见[课表管理](timetables.md)和[学期设置和周次校准](term.md)。快速切周时 ViewModel 取消旧请求，只有最后一次选择可以更新结果。

| state.content | 显示方式 |
| --- | --- |
| WeekContent.Loading | 显示加载进度 |
| WeekContent.NoTerms | 没有课表时提供新建入口 |
| WeekContent.Error | 失败提示和重试按钮 |
| WeekContent.Ready | 从 content.schedule 取数据。空周仍显示日期栏和网格，保留左右滑动 |

调试加载、失败或无学期样式时，可临时在 MainActivity 的 CugTheme 块中用下面的调用替换原页面调用，分别换成 Loading、Error 或 NoTerms。此方式只检查布局，提交前恢复真实回调。

```kotlin
ScheduleScreen(
    state.copy(content = com.sconance.cugschedule.presentation.WeekContent.Error),
    onAction = {}
)
```

## 4. 把课程放到网格中

业务层用 `listTerms()` 获取学期，再通过 `loadWeek(termId, week)` 返回目标周的 WeekSchedule。返回值已经按周展开，前端无需再次过滤单双周。

- 日期列从 week.monday 开始，周一到周日共七列。用 `lesson.date.dayOfWeek.value - 1` 得到 0 到 6 的列索引。
- Meeting、LessonSlot 和 Lesson 的 fixed 为 ClassTime 时使用固定起止时间，精确到分钟，开始时间必须早于结束时间。旧数据缺省为 null，按节次计算。节次从 1 开始，首尾都计入。以 Period.number 匹配 firstPeriod 和 lastPeriod，再从首节 start 与末节 end 取时间。不要写死每天节数、课长或校区作息。
- 网格线默认关闭。课程卡片按节次排布，固定时间用 ExamGrid.start 和 finish 映射到实际日期的作息轴，重叠时点开列表选择。冲突检测按校区和日期换算实际起止时间，首尾相接不算冲突。
- occurrenceId 标识一次上课，可用作 Compose 列表 key。courseId 标识同一课程，适合分配稳定颜色。room 和 teacher 可为空，缺失时隐藏对应行。
- 实际节次与切换规则见[校区作息与换季周](campus.md)，课程时间统一用 week.timeOf(lesson)。

## 5. 提交前自测

| 场景 | 预期 |
| --- | --- |
| 20 周学期的前一周、后一周 | 分别显示「第0周 · 未开学」「第21周 · 已结课」，仍可继续翻周 |
| 点选其他日期后进入设置或考试表再返回 | 原日期继续高亮。翻到其他周不自动选中周一 |
| 新增 13 门不同名称的课程 | 自动配色不重复，同名课程共用颜色 |
| 复制课表后在副本修改颜色 | 原表配色不变，背景和排版初始一致 |
| 一张考试表关联两张课表，删除其中一张课表 | 考试内容保留，仅解除已删课表的关联 |
| 连续快速切周，再旋转屏幕 | 保留最后选中的周次，标题和课程对应 |

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:lintDebug
```

[单元测试](../app/src/test/kotlin/com/sconance/cugschedule/ScheduleTest.kt)覆盖数据及状态逻辑。前端提交 feature/week-ui 分支并向 main 发起 PR，附关键页面截图。不要提交 local.properties、签名文件、真实课表或教务凭据。

## 6. 课程管理

[课程表单与增删改接入指南](courses.md)提供多个时间地点、单双周和自选周次的完整示例。详情可读取 Lesson，编辑须从 week.courses 取整门课。[单次调课、停课、补课与撤销](adjustments.md)共用课程编辑事件。[教务与 ICS 导入](import.md)已接入 ImportHost。

## 课表显示设置

从「设置 → 课表显示设置」打开。DisplaySettings 编辑临时副本，保存后按 activeTableId 写入独立的 SharedPreferences，取消会丢弃本次修改。恢复默认后仍需保存，不影响课程配色。课程管理页点击「配色」即可修改，同一课表内同名课程共用颜色，颜色选择器支持色板与色相、饱和度、亮度滑杆。点击确定后立即为同组所有 ID 写入相同的值。背景支持默认渐变、自选颜色和系统照片选择器授权的单张图片。深色背景会调浅，图片会叠加浅色底以保证可读性。选图后将按显示尺寸采样的图片保存在应用私有目录。旧版背景首次读取成功后自动迁移，后续启动预加载本地副本和模糊结果，内存缓存限制为 12 MiB。清空缓存会移除模糊副本，保留已设置的壁纸。

课程字号范围为 9–20 sp，节次高度为 48–140 dp。周末默认显示，非本周课程和教师默认隐藏，教室和开课时间默认显示。字段开关只影响周视图卡片，详情保留完整信息。

日期栏和课程列共用 DisplayOptions.dates。非本周课程由 WeekSchedule.placeholders 临时生成，只显示不占用本周实际课程和原调停课时段的常规安排，灰色标注，不参与导入、提醒和冲突计算。

## 学期、校区与考试表

导入成功后点「调整课表设置」，或从「设置 → 管理全部课表」进入 TableSettings。通过 SelectTable 切换当前课表。TableEdit.Configure 一次保存名称、开学日、总周数、校区、当前周校准和默认选择。第一周从开学日期所在周的周一开始。手动校准以今天所在周为基准，修改开学日将关闭校准。普通课程随教学周移动，调补课目标和考试保留实际日期。若课次超出校区或学期范围，保存失败并保留原设置。

ExamBook 管理命名考试表，ExamTable.targets 是关联课表 ID 集合。ExamScreen 负责导入预览、增量同步、重命名、关联和删除。ImportHost 通过 exams 提供 forWeek 结果。ExamGrid 按考试当天作息换算起止位置，课间端点按需展开，同一时段课程与考试分栏。隐藏周末或时间格式无法识别时仍保留摘要入口。手动写入用 changeExam，教务预览用 compareExams，确认时由 ExamSync.merge 应用选中的更新。详见 [考试安排](import.md#考试安排)。


## 手动编辑入口

- 在教学周内点空白节次预填星期、当前周和节次，或从「＋」新建。每个时段分别设置星期、节次、教室和周次。全选、单周、双周会替换当前时段的周次集合，可再逐周点选。
- 点课程卡片选择整门编辑、单次调课、停课、补课或删除。长按单门课直接编辑，重叠时先选课程。非本周占位卡不提供单次调停课。
- 「课程」显示整学期课程，包含已停课和本周未排课的记录。撤销操作使用原 occurrenceId。CourseEditor 通过 ScheduleAction.EditCourse 提交，失败保留表单，成功后刷新周视图。
- 「设置 → 管理全部课表」提供新建、打开、复制、重命名、设为默认及删除。删除需二次确认。即使当前没有课表也能打开管理页面。复制保留课程、调课记录和显示偏好，考试表按需另行关联。删除课表时清理对应显示偏好并解除考试关联。


## 跨校区上课

Meeting、LessonSlot 和 Lesson 的 campus 为空时跟随课表，非空时固定在指定校区。手动编辑时每个时段独立选择，调课和补课也可单独指定。课程卡片与详情使用 WeekSchedule.timeOf(lesson)，按实际日期和校区换算。左侧时间轴使用 gridPeriods(date)，以课表校区为准，需要时额外显示未来城第 11、12 节。跨校区卡片标出校区，点击查看完整起止时间。校区差异不会改变考试的绝对时间。


## 手动保存前的时间冲突检查

ImportHost 拦截手动课程提交，使用 courseConflicts 在副本上应用变更。ExamScreen 对单场编辑使用 examConflicts，按关联课表逐张加载考试日期所在周。两者通过 ConflictDialog 返回修改或确认保存。

同一天两个时间区间满足 startA < endB 且 startB < endA 才冲突。按实际校区、日期和作息换算，连堂课按整段计算，不增加跨校区通勤时间。扫描真实课次，忽略停课、调走的原课与编辑对象自身。考试还会检查本考试表及关联课表下的其他考试表。时间待定或格式无法解析的考试不参与时间比较。已存在的完全重复考试和非法时间仍由输入校验拦截。此流程不改变教务及 ICS 批量导入的预览规则。


## 课程信息

CourseDraft.info 与 ImportedLesson.info 共用 CourseInfo，包含 credits（非负十进制文本）、code（保留前导零）、teachingClass、assessment 和 notes。空字符串表示未填写。按课程保存，所有时段和调课共享。详情从 week.courses 按 lesson.courseId 获取。添加和整门编辑页面展开课程信息填写，清空后保存即可删除字段。旧存档缺少这些键时默认留空。


## 课表分享

「更多 → 分享课表」打开 ShareScreen。图片按当前浏览周的实际时钟绘制七天，宽 2160 像素，显示课程颜色，含屏幕外的时段。短时段和重叠时可能省略部分文字。ICS 默认整学期，可切到当前浏览周，按武汉时间换算为 UTC，每次实际安排独立生成事件，无提醒。重复导入同一文件是否去重取决于接收方日历。

exportEvents 使用实际课次，包含调课与补课，排除停课、未上课的占位卡以及没有明确日期时间的考试。可以关闭教室、教师或考试。课表名称、课程名称、校区和时间会出现在导出内容中。不会分享座号、备注或背景照片。系统文件选择器保存副本，系统分享使用 FileProvider 临时只读 URI。重新导入本应用生成的 ICS 时识别校区并跳过考试，避免将考试当作普通课程。


## 底部导航与考试视图

课表和考试表是两个底部标签。考试表的「周视图」按周一分组，支持跳转考试周。时间待定的考试显示在「列表」中。经典风格使用横向表格，山岚玻璃使用卡片列表。两种风格均可筛选字段，详情始终显示完整信息。两种视图均可点开详情后编辑、删除。

「考试表名称与关联课表」维护关联关系。DisplayOptions.showExams 按课表保存，默认开启。关闭后周课表不显示考试，不删除考试或解除关联，也不关闭冲突检测。分享页默认值跟随该设置，仍可单独调整。

## 交互与状态

- SettingsHub 管理设置入口，ImportCenter 分发导入操作。「关于」内点击版本号复用启动时的检查逻辑。见[版本与学期配置](updates.md)。
- 课表和考试表共用 WeekPager。普通切周通过 projectWeek 复用学期快照，编辑和导入后重新加载。日期栏通过 Campus.changeOn 判断当天是否切换作息。
- TableEdit.Configure 在开学日不变时可通过 preserveCalibration 保留手动校准。用户选择恢复按开学日计算时清除校准。
- 课程编辑页按上课时段组织表单。离开有改动的表单时，可选择继续编辑或放弃修改。

## 页面与偏好

- PageTitle 和 BackDisc 用于页面标题与返回操作，FormSection 用于表单分组，HubRow 用于设置与导入入口。
- 「设置 → 数据管理 → 清空缓存」二次确认后清除 WebView 登录状态、网页缓存和分享临时文件，保留课表、考试及显示偏好。
- general 中的 defaultCampus 保存校区枚举名称。新表使用 preferredCampus 预选，CampusPair 并排显示两个校区。已有表以自身配置为准。
- DisplayOptions.resolved 在渲染前为未指定颜色的课程分配色板。保留原有 12 个基础色，按需扩展并避开手动配色。课程管理、周课表和图片导出共用这套规则，持久化只保存用户选色。
- 考试数据变化或切换课表时重建按周一分组的索引。导出任务串行执行，避免同时持有多张高清位图。

## 跨页面回归检查

- 在课表中打开考试详情，关闭后回到原课表。切换周次保留选中日期，点击「今日」恢复今天。
- 导入考试时只检查本次选择新增或更新的记录，按实际日期和时段与关联课表及其他考试比较。取消更新后重新检查，返回修改时保留输入。
- 修改全局外观后切换课表，确认每张表仍使用自己的背景和排版。复制课表后单独编辑配色，删除副本后确认原表和考试数据仍保留。

## 今日状态和桌面课表

课表显示设置按表保存当前时间线、进行中高亮和已结束课程淡化。三项默认关闭。时间线按今天所在列的校区作息定位，未展开的课间停在两节课的分界处。课程状态按每次上课的实际校区判断，开始时刻计入，结束时刻移出。课程管理可搜索名称、教师、代码、教学班、教室和临时调课地点。

桌面提供 2×1 当前或下一节、4×2 考试倒计时、2×2 今日剩余、4×2 今日课程、4×2 近日课程和 4×4 本周课表。点「⋯」选择课表、字号、背景颜色、不透明度和圆角。近日课程可选从今天起的 1 至 7 天，默认 3 天。列表放不下时点页码循环翻页。周视图可选显示当天作息。

小部件使用本机课程、调课和考试数据。考试倒计时可跟随课表或独立选择多个考试表，支持隐藏考场和座位号。打开事件时按来源读取最新安排。修改课程后触发刷新，未变更的布局跳过绘制。翻页只刷新当前实例，跨天回到第一页。课程边界使用非唤醒闹钟，休眠时可能延后。小部件无需通知权限。

## 本地提醒

「设置 → 通知与提醒」控制课前、考试、倒计时和明日概览。跟随模式下读取默认课表及关联考试表，自定义模式允许空选择。单课设置跟随全局开关。未来七天使用与调度相同的去重、延后和忽略规则。选择忽略可在计划页恢复。

倒计时默认最多提前 7 天显示，可设 1 至 365 天。默认按同一考试表、相邻考试间隔不超过 45 天判断接续，支持跨表接续或首场前显示。按起止日期限定考试范围后，最后一场结束提示只看范围内的考试。

「设置 → 权限与后台运行」展示系统通知、各渠道、精确闹钟和安装更新权限。调度记录仅保留最近 8 条状态。立即测试与一分钟定时测试使用课前提醒渠道。验收时分别检查拒绝通知、关闭单个渠道、恢复授权、开机和系统时间变更。
