# 数字健康 · Digital Wellbeing

![Build APK](https://github.com/114514art/-2/actions/workflows/build.yml/badge.svg?branch=main)

一个仿 Windows 10 开始菜单磁贴风格的安卓屏幕使用时长统计应用。每小时采集一次各应用的前台使用时长写入本地数据库，主界面按当天时长排序展示。

同时支持局域网共享：受控方把数据以 HTTP 接口开放给同一 WiFi 下的监控方查看，监控方可为指定应用配置使用限制。

> 无账号、无云端、无需 Root。数据只保存在手机本地，查看时走局域网直连。

---

## 功能

- **免 Root 统计**：基于系统 `UsageStatsManager` 读取各应用前台使用时长
- **每小时自动采集**：`WorkManager` 周期任务，写入本地 Room 数据库
- **磁贴界面**：直角纯色方块 + 细体大数字，按压泛白反馈；磁贴颜色由包名稳定哈希从 Win10 强调色板取色，同一应用始终同色
- **双角色**：启动时选择「监控方」或「受控方」，两种界面形态
- **局域网共享**：内置 HTTP 服务（默认端口 `8848`），通知栏常驻显示访问地址
- **访问密码**：共享接口需密码校验
- **使用限制**：监控方为指定应用配置限额，受控方通过无障碍服务执行拦截
- **隐私排除**：把应用加入排除列表后，该应用不出现在共享数据中
- **自定义上报时长**：本机显示真实数据，单独指定对监控方呈现的数值
- **前台服务 + 开机自启**：共享与采集在后台持续运行

## 界面结构

| 页面 | 说明 |
| --- | --- |
| 身份选择 | 两块大磁贴：监控方（蓝）/ 受控方（青） |
| 受控方主页 | 顶部标题栏 + 搜索框；「今日使用时长」宽磁贴、四个快捷磁贴（共享 / 密码 / 无障碍 / 电池）、应用磁贴网格 |
| 监控方页面 | 连接面板、对方总时长宽磁贴、限制配置面板、应用磁贴网格 |

快捷磁贴「点亮 = 已开启，深灰描边 = 未开启」，点击直接切换；点应用磁贴弹出操作菜单（隐私排除 / 自定义上报时长）。

## 下载与安装

1. 打开仓库的 **Actions** → **Build APK**，选择最新一次成功的运行
2. 页面底部 **Artifacts** 下载 `DigitalWellbeing-debug-apk`
3. 解压得到 `.apk`，传到手机侧载安装（需在系统设置中允许安装未知来源应用）

也可用 Actions 页右上角的 **Run workflow** 手动触发一次构建。

**系统要求**：Android 8.0（API 26）及以上，`targetSdk 34`。

## 使用流程

### 受控方（共享自己的使用数据）

1. 启动后选「受控方」
2. 按提示开启「使用情况访问权限」（系统设置 → 特殊应用权限 → 使用情况访问）
3. 点快捷磁贴「共享」启动局域网服务，通知栏显示 `本机IP:8848`
4. 点「密码」设置访问密码
5. 如需应用拦截，再开启无障碍服务

### 监控方（查看对方）

1. 启动后选「监控方」
2. 在同一 WiFi 下输入对方的 `IP:端口` 与访问密码
3. 查看对方今日总时长与各应用明细，在限制面板为应用配置限额

## 自定义上报时长

本机磁贴始终显示系统真实使用时长。点应用磁贴 →「指定共享时长」：

1. 填写小时和分钟（例如真实 1 小时，填 `0` 小时 `10` 分钟）
2. 本机仍显示 1 小时，磁贴下方标注「对方看到：10 分钟」
3. 对方刷新后，该应用时长与今日总计按所填数值计算
4. 「恢复真实时长」取消覆盖

该设置只影响对外共享的数值，不改变本机统计与数据库记录。

## 局域网接口

| 接口 | 方法 | 说明 |
| --- | --- | --- |
| `/usage` | GET | 返回当日使用数据 JSON（各应用时长、总计） |
| `/block-config` | GET / POST | 读取或下发限制配置 |

地址形如 `http://192.168.1.23:8848/usage`，请求需带请求头 `x-auth-token: <访问密码>`。服务由前台服务维持，退出应用后仍在运行，可在通知栏点击关闭。

```bash
curl -H "x-auth-token: 你的访问密码" http://192.168.1.23:8848/usage
```

## 从源码构建

需要 JDK 17+ 与 Android SDK 34（含 build-tools）。

```bash
./gradlew :app:assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
```

Windows 下用 `gradlew.bat`。也可用 Android Studio（Hedgehog 及以上）直接打开项目运行。

**Release 签名（可选）**：`app/build.gradle.kts` 会从项目根目录的 `keystore.properties` 或同名环境变量读取签名信息，两者都缺失时仍可编译出未签名包。

```properties
RELEASE_STORE_FILE=release.jks
RELEASE_STORE_PASSWORD=******
RELEASE_KEY_ALIAS=release
RELEASE_KEY_PASSWORD=******
```

CI 中对应 `RELEASE_STORE_BASE64`（jks 的 base64）、`RELEASE_STORE_PASSWORD`、`RELEASE_KEY_ALIAS`、`RELEASE_KEY_PASSWORD` 四个 Secrets，未配置时跳过签名。

## 项目结构

```
app/src/main/java/com/example/digitalwellbeing/
├── MainActivity.kt              受控方主页
├── ViewerActivity.kt            监控方页面
├── RoleSelectActivity.kt        身份选择
├── UsageStatsHelper.kt          系统使用统计读取
├── UsageWorker.kt               每小时采集任务
├── data/                        Room 实体/DAO + 各类偏好存储
├── network/                     NanoHTTPD 服务 + 前台服务
├── service/                     无障碍拦截服务
└── ui/                          磁贴绘制与自定义布局

desktop-controller/              Windows WPF 桌面控制器（C# / .NET）
.github/workflows/               Build APK / Build Windows Controller
```

## 桌面控制器

`desktop-controller/` 是一个 .NET WPF 程序，在 Windows 上连接手机接口查看数据。修改该目录会触发 **Build Windows Controller** 工作流，产物为 Windows exe。

## 权限说明

| 权限 | 用途 |
| --- | --- |
| `PACKAGE_USAGE_STATS` | 读取各应用前台使用时长（需在系统设置中手动授予） |
| `INTERNET` / `ACCESS_WIFI_STATE` / `ACCESS_NETWORK_STATE` | 局域网共享与连接 |
| `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_DATA_SYNC` | 共享服务常驻运行 |
| `POST_NOTIFICATIONS` | 显示共享状态通知 |
| `RECEIVE_BOOT_COMPLETED` | 开机恢复采集与共享 |
| `QUERY_ALL_PACKAGES` | 枚举已安装应用以统计与展示 |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | 避免后台任务被系统杀死 |

无障碍服务仅用于应用拦截，不上传任何内容。应用无网络上传逻辑，数据不出局域网。

## 技术栈

Kotlin · Room · WorkManager · NanoHTTPD · AndroidX（AppCompat / RecyclerView / ConstraintLayout）· AGP + KSP

## 免责声明

本项目面向个人设备与已获得授权的设备。使用前请确保对方知情并同意数据共享与使用限制功能。

## 许可证

未指定许可证。如需复用请先联系作者。
