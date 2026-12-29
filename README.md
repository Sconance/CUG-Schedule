# CUG-Schedule

面向中国地质大学（武汉）的非官方 Android 课程表，使用 Kotlin、Jetpack Compose 和 Material 3。

**[前端开发与联调指南](docs/frontend.md)** · [页面入口](app/src/main/kotlin/com/sconance/cugschedule/ui/ScheduleScreen.kt) · [数据接口](app/src/main/kotlin/com/sconance/cugschedule/contract/ScheduleContract.kt)

首次打开时可手动添加课程，也可从「设置 → 导入与同步」进入[教务课表、考试或 ICS 导入](docs/import.md)。课表和考试表均可离线查看。

支持[多课表管理](docs/timetables.md)、[学期设置与周次校准](docs/term.md)、[校区作息与换季周](docs/campus.md)、校区偏好保存、[手动课程管理](docs/courses.md)和[单次调课、停课、补课与撤销](docs/adjustments.md)。

## 外观

在「设置 → 主题与课表显示 → 界面风格」选择经典或山岚玻璃并保存。风格全局生效，背景图片、透明度、课程配色和排版按课表保存。选择默认背景可恢复山岚。

## 教务同步

考试表支持增量导入，自动跳过重复场次。时间、考场和座位号变化可逐场确认，手动维护的考试保留。课程优先按课程代码与教学班匹配。

## 课表与考试

- 左右滑动切周，点周次跳转。南望山作息调整当天，日期与「夏」或「冬」上下轮换。课程页支持按课程名或教师搜索。
- 考试表提供周视图和列表。列表可筛选显示字段，时间待定的考试可先保存，再补充时间。
- 在「设置」中选择启动课表，调整主题、排版密度、课程圆角、背景透明度和显示内容，也可分享高清图片、导出 ICS 或检查更新。

使用 Android Studio 打开仓库根目录，使用 JDK 21 和 Android SDK 37，在 Android 8.0 及以上设备运行 app。

Windows PowerShell 下执行以下命令验证工程。

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:lintDebug
```
