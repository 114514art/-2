# 数字健康 (Digital Wellbeing) - 应用使用时长统计

一个仿系统"数字健康"功能的安卓应用：每小时读取一次各应用的前台使用时长，并在主界面展示当天各应用的使用时长排行。

## 上传 GitHub 并用 Actions 自动打包 APK

仓库已包含 Gradle Wrapper 和 `.github/workflows/build.yml`。推到 GitHub 的 `main` 或 `master` 后会自动编译。

1. 打开 [https://github.com/new](https://github.com/new) 新建仓库（可公开可私有），仓库名随意，例如 `digital-wellbeing`。
2. **不要**勾选 “Add a README”（空仓库更好传文件）。
3. 创建后点 **uploading an existing file**，把本项目**解压后的全部文件**拖进去（要能看到 `.github`、`app`、`gradlew`、`gradle` 文件夹）。
4. 提交说明填 `init`，点 **Commit changes**。默认分支是 `main` 就会立刻触发 Action。
5. 打开仓库的 **Actions** 页，点正在跑的 **Build APK**，等绿勾。
6. 页面最下面 **Artifacts** 下载：
   - `DigitalWellbeing-debug-apk`：可直接安装的调试包
   - `DigitalWellbeing-release-apk`：未配置签名时也可能有未签名包

手动再跑一次：Actions → Build APK → **Run workflow**。

签名（可选）：在仓库 Settings → Secrets and variables → Actions 添加

- `RELEASE_STORE_BASE64`（jks 的 base64）
- `RELEASE_STORE_PASSWORD`
- `RELEASE_KEY_ALIAS`
- `RELEASE_KEY_PASSWORD`

不配也能出 debug APK。

桌面控制器改动会触发 **Build Windows Controller**，产物是 Windows exe。

## 功能

- 读取系统使用情况统计（`UsageStatsManager`），无需 Root
- 引导用户开启"使用情况访问"权限
- 使用 `WorkManager` 每小时统计一次，写入本地 Room 数据库
- 主界面直接查询"今天"的实时使用数据并按时长排序展示
- **指定共享时长**：本机显示真实时间，可单独指定对方看到的时长

## 如何本地运行

1. 用 Android Studio（建议 Hedgehog 及以上版本）打开本文件夹
2. 等待 Gradle Sync 完成，运行到手机或模拟器（minSdk 26，Android 8.0+）
3. 首次打开会提示"开启使用情况访问权限"

## 指定对方看到的时长

本机列表始终显示系统真实使用时长。每个应用右侧有「指定共享时长」：

1. 填写小时和分钟（例如真实 1 小时，填 `0` 小时 `10` 分钟）
2. 本机仍显示 1 小时，条目下会标「对方看到：10分钟」
3. 对方刷新后，该应用时长和今日总计都按你填的数字计算
4. 「恢复真实时长」可取消覆盖

## 局域网共享

- **开启共享给对方查看**：局域网接口 `http://本机IP:8848/usage`，通知栏常驻提示
- **查看对方手机**：同一 WiFi，输入对方 `IP:端口` 和访问密码
