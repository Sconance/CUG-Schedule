# CUG-Schedule

面向中国地质大学（武汉）的非官方 Android 课程表，使用 Kotlin、Jetpack Compose 和 Material 3。

**[前端开发与联调指南](docs/frontend.md)** · [页面入口](app/src/main/kotlin/com/sconance/cugschedule/ui/ScheduleScreen.kt) · [数据接口](app/src/main/kotlin/com/sconance/cugschedule/contract/ScheduleContract.kt)

当前提供可切周的联调页和虚构课表，支持离线查看样例。后端已支持[多课表管理](docs/timetables.md)、[学期设置与周次校准](docs/term.md)、[校区作息与换季周](docs/campus.md)、校区偏好保存、[手动课程管理](docs/courses.md)和[单次调课、停课、补课与撤销](docs/adjustments.md)。已接入[教务网页与 ICS 导入](docs/import.md)，教务登录仍待真机联调。正式编辑表单和校历尚未接入。

使用 Android Studio 打开仓库根目录，使用 JDK 21 和 Android SDK 37，在 Android 8.0 及以上设备运行 app。

Windows PowerShell 下执行以下命令验证工程。

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:lintDebug
```
