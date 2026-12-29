# 课表导入

[接口](../app/src/main/kotlin/com/sconance/cugschedule/contract/Import.kt) · [导入页面](../app/src/main/kotlin/com/sconance/cugschedule/ui/ImportScreen.kt) · [测试](../app/src/test/kotlin/com/sconance/cugschedule/ImportTest.kt)

## 教务网页

1. 在首页点「教务导入」，应用内 WebView 打开[地大信息门户](https://i.cug.edu.cn/)。在学校网页内完成登录，并从门户进入教务系统，建立教务会话。不要在课表应用中另设账号密码输入框。
2. 在学校网页内手动找到「学生个人课表」。应用只提供信息门户入口，不会直接打开教务地址。选择学年和学期，点「查询」，使用「表格」视图。等待目标课程显示后点底部「导入当前课表」。
3. 选择已有课表追加，或新建并填写名称、开学日、总周数、校区。周次按目标表的有效第一周换算，请核对手动校准。预览中检查日期、节次、场地和冲突，再确认写入。取消或仅预览不会新建课表。

若出现「该页面无效」，点「更多 → 返回信息门户」，在门户内手动进入教务系统。若统一认证连接失败，请检查校园网络并点击「重试」。桌面浏览器的登录状态不会自动带入 Android。只允许学校 HTTPS 主页面，提取按钮仅在 jwgl.cug.edu.cn 下读取显示中的课程格及是否存在其它课程。应用不读取账号、密码或 Cookie，不上传课表。WebView 自身可能保留登录会话，使用共享设备时请在学校页面退出账号。

支持同格多课、分段周次、单双周、指定周、不同教师和地点。去除课名中的讲课星号和开头的【调】，使用查询结果给出的实际安排，无法据此还原调整前记录。待筛选课程与无排课时间的其它课程仅提示。教务页的学期不自动覆盖目标表校历。

## 浏览器显示

- 默认从首次请求就使用电脑浏览器标识，自动模式为门户、统一认证和教务页面使用宽版布局。登录后在「应用中心」手动点击「教务管理」。如需手机版，可在「更多」选择「用手机站重新打开门户」，这会重新加载门户并离开当前页面。只有进入教务域名后才显示底部导入按钮。
- 点「更多」可以切换手机排版、电脑排版或自动适配。排版切换只调整视口，不刷新页面。若门户的菜单超出屏幕，尝试电脑排版；若登录框太小，切回手机排版。
- 双指缩放可查看课程细节。「更多 → 重置缩放」恢复整页显示。旋转屏幕或调整窗口宽度时重新适配，保留当前页面。刷新会重新请求网页。
- 课表入口需要先在门户内完成登录并手动打开。桌面浏览器和应用的 WebView 不共享登录会话。

## ICS 日历

用系统选择器打开 UTF-8 的 .ics，最大 2 MiB。按武汉时间换算日期和节次，无时区时按武汉当地时间。只导入时间能精确对应目标校区首节开始、末节结束的事件。跨季时逐日匹配。时间不符、全天、学期外和不支持的规则会提示跳过。

支持单次、每日或每周重复，含 INTERVAL、COUNT、UNTIL、BYDAY、WKST、EXDATE 和以 UID 关联的 RECURRENCE-ID 改期。支持 UTC、标准时区 ID、折行、DTEND 或时长。自定义时区定义、RDATE 和月度重复未支持。每批最多 5000 次课，超限请拆分。

## 预览和冲突

同一日期、起止节次、名称、老师和教室均一致的课次跳过。已调走或停掉的原课也参与查重，避免重复导入将其恢复。按实际出勤安排检查与已有课表及同批课次的节次重叠。默认跳过冲突涉及的所有新课次，勾选保留后全部追加，原课和变更均不覆盖。相同课名与教师在本批内合并，多组日期分别生成周次集合。不同老师分开保存。

## 给前端

ImportHost 包裹原 ScheduleScreen。更换前端布局时保留以下状态流。

- 选择来源得到 ScheduleSource，选择目标得到 ImportTarget.Existing(id) 或 ImportTarget.New(TableEdit.Create(...))。
- 发送 ScheduleAction.PreviewImport(source, target)，观察 state.importState。Reading 可取消。Preview.plan 提供 lessons、duplicates、conflicts、warnings 和 courses(includeConflicts)。数量按上课次数统计。
- 用户确认后发送 ScheduleAction.ConfirmImport(includeConflicts)。Saving 禁用重复操作。提交前再次检查目标，发生变化时重新预览。成功后自动打开目标表，不改变原有默认表。
- 取消或消费结果发送 ScheduleAction.CloseImport。新来源实现 ScheduleSource.parse(table)，归一化为 ParsedSchedule 和 ImportedLesson，无需自行操作课程文件。不要在日志、测试或提交中放入真实网页、身份信息或会话数据。

## 验证范围

桌面浏览器已核对表格 DOM 字段，解析与冲突检查使用合成数据测试。Android 模拟器已完成 ICS 导入。模拟器访问学校统一认证时遇到连接中断，尚未验证登录后在 Android 内从网页导入的完整流程。
