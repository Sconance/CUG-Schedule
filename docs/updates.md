# 版本与学期配置

## 修改默认开学日期

直接在 GitHub 上编辑 [config/semester.json](../config/semester.json)，把 revision 改为比上次更大的正整数，startDate 改为新的第一周开学日。下面以一次假设的更新为例。

```json
{
  "revision": 2,
  "startDate": "2027-03-01"
}
```

将改动提交到 main 即可，无需构建 APK 或创建 Release。若要撤回日期，使用更大的 revision 再提交原日期。

可在「设置 → 关于」选择启动时自动检查或点击版本号手动检查。两种方式都会读取[公开配置地址](https://raw.githubusercontent.com/Sconance/CUG-Schedule/main/config/semester.json)。GitHub 缓存刷新后，客户端在下一次成功检查时应用新值。

- 新建课表、教务或 ICS 导入新表会预填开学日期，用户可在保存前修改。
- 已手动选定的日期、已有课表、复制的课表以及当前周校准均保持原值。
- 无网络、无效日期或较旧的配置不会替换上次生效的值。首次离线使用内置配置。
- 配置只包含序号与日期。功能和代码变更需要发布新版 APK。

## 发布应用更新

1. 提升 app/build.gradle.kts 中的 versionCode 与 versionName，使用与已安装版本兼容的签名构建 APK。
2. 在 [GitHub Releases](https://github.com/Sconance/CUG-Schedule/releases) 填写更新说明并上传 APK。正式版标签采用 `v0.4.0` 格式。Beta 标签采用 `v0.4.0-beta.4` 格式，在 GitHub 勾选 Pre-release。
3. Beta 客户端从最近 20 个发布中选择版本号最高的 Beta 或正式版。同一版本的正式版优先于 Beta。正式版客户端使用最新正式发布接口。点击「立即更新」后，应用直接下载 GitHub 提供的 APK。
4. 安装包必须命名为 `CUG-Schedule-<完整标签>.apk`，例如 `CUG-Schedule-v0.4.0-beta.4.apk`。GitHub 资产需处于 uploaded 状态且提供 SHA-256 摘要和文件大小。客户端会验证下载来源、大小、摘要、包名、签名、版本名称及递增的版本码。
5. 首次安装时可能需要在系统设置中允许该来源安装应用。返回后由系统安装器请求确认。清空缓存可删除安装包。
