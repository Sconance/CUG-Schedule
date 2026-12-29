# CUG-Schedule

面向中国地质大学（武汉）的非官方 Android 课程表项目。目前仅包含空白启动页，尚未实现课程表功能。

## 本地开发

使用 Android Studio 打开仓库根目录，安装 Android SDK Platform 37，使用 JDK 21 同步 Gradle。选择 app 模块，在 Android 8.0 或更高版本的设备上运行。

在 Windows PowerShell 中执行以下命令构建调试包并运行静态检查。

```powershell
.\gradlew.bat :app:assembleDebug :app:lintDebug
```
