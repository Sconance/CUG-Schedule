# CUG-Schedule

面向中国地质大学（武汉）的非官方 Android 课程表，使用 Kotlin、Jetpack Compose 和 Material 3。

**[前端开发与联调指南](docs/frontend.md)** · [页面入口](app/src/main/kotlin/com/sconance/cugschedule/ui/ScheduleScreen.kt) · [数据接口](app/src/main/kotlin/com/sconance/cugschedule/contract/ScheduleContract.kt)

当前提供可切周的联调页和虚构课表，支持离线查看样例。校历、教务导入、课程编辑和持久化尚未接入。

使用 Android Studio 打开仓库根目录，使用 JDK 21 和 Android SDK 37，在 Android 8.0 及以上设备运行 app。

Windows PowerShell 下执行以下命令验证工程。

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:lintDebug
```
