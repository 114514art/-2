# 数字健康 (Digital Wellbeing) - 应用使用时长统计

一个仿系统"数字健康"功能的安卓应用：每小时读取一次各应用的前台使用时长，并在主界面展示当天各应用的使用时长排行。

## 功能

- 读取系统使用情况统计（`UsageStatsManager`），无需 Root
- 引导用户开启"使用情况访问"权限（系统隐私保护，无法代码直接授权）
- 使用 `WorkManager` 每小时统计一次，写入本地 Room 数据库，为后续做历史趋势/周报等功能打基础
- 主界面直接查询"今天"的实时使用数据并按时长排序展示

## 如何运行

1. 用 Android Studio（建议 Hedgehog 及以上版本）打开 `DigitalWellbeing` 文件夹
2. 首次打开时 Android Studio 会提示 "Gradle wrapper not found"，点击自动生成/使用本地 Gradle 即可（因为构建环境无网络，未预置 gradle-wrapper.jar）
3. 等待 Gradle Sync 完成，直接运行到手机或模拟器（minSdk 26，即 Android 8.0+）
4. 首次打开 App 会提示"开启使用情况访问权限"，点击后跳转系统设置，找到本应用并允许

## 项目结构

```
app/src/main/java/com/example/digitalwellbeing/
├── MainActivity.kt          # 主界面：权限检查 + 展示今日使用排行
├── UsageStatsHelper.kt      # 封装 UsageStatsManager 的查询/权限逻辑
├── UsageWorker.kt           # WorkManager 后台任务，每小时统计一次并存库
├── AppUsageAdapter.kt       # RecyclerView 适配器
└── data/
    ├── AppUsageRecord.kt    # Room 实体：一条使用记录
    ├── AppUsageDao.kt       # 数据库操作
    └── AppDatabase.kt       # Room 数据库
```

## 使用时长统计修复（新增）

修复了之前使用时长明显偏大、不合理（比如实际才用手机 2 小时却显示 8 小时多）的问题。原因是旧代码用的 `queryUsageStats` 接口在查询范围较小时，会把系统内部整个统计"桶"的时长算进来，而不是精确按你要求的时间范围裁剪。现在改成读取"应用切到前台/切到后台"的原始事件（`queryEvents`），自己精确计算每次停留时长再累加，数字应该会准确很多。

## 图标与应用名显示（新增）

- 列表现在显示每个应用的**真实图标**，不再是包名
- 修复了部分应用只能显示包名（如 `com.tencent.tmgp.dfm`）而不是中文名（如"三角洲行动"）的问题——原因是安卓 11+ 默认限制 App 之间互相查看信息，已在 Manifest 里声明 `QUERY_ALL_PACKAGES` 权限解决
- 局域网查看模式下，图标由被查看的手机端编码后随数据一起传过来，同样能看到对方的应用图标

## 局域网共享功能（新增）

主界面底部新增两个按钮：

- **开启共享给对方查看**：开启后会在局域网内运行一个只读的数据接口（`http://本机IP:8848/usage`），并在通知栏常驻一条**不可清除**的提示，明确告知"正在共享"，关闭共享或点通知都能随时回到 App 关掉
- **查看对方手机**：在对方已经开启共享、且**两台手机连接同一个 WiFi** 的前提下，输入对方 App 里显示的 `IP:端口`，即可查看对方今天的应用使用时长

设计原则：共享必须由被查看的一方在自己手机上手动开启，且开启期间会有持续可见的通知提醒，不会做成后台静默运行、单方面被查看却不知情的功能。

## 已知限制（后续可以让我继续加）

- `WorkManager` 的周期任务在应用长时间不打开、或手机进入深度休眠/被系统电池优化限制时，触发时间可能有延迟（这是系统限制，并非 bug）
- 目前只统计"今天"，历史数据已经存入数据库但还没有做可视化界面（比如周/月趋势图）
- 还没有做单个应用的使用限制/提醒功能

告诉我你接下来想加什么功能（比如按周查看、设置每日限额提醒、桌面小组件等），我再继续完善。

## Windows 桌面控制端（新增）

`desktop-controller/` 目录下是一个跑在 Windows 10 上的桌面程序（C# WPF），跟手机端用同一套局域网 HTTP 接口对接：

- 查询对方手机今日各应用使用时长（含图标）
- 设置/取消限制某个应用（点击列表里"限制"按钮）
- 设置每日总使用时长上限
- **修改规则必须输入对方手机主界面显示的配对 PIN**，PIN 不对会被手机端拒绝

### 编译方式

跟安卓 apk 一样，用 GitHub Actions 云端编译，本地不需要装 Visual Studio / .NET SDK：

1. 把代码推送到 GitHub 仓库（`desktop-controller/` 目录和新增的 `.github/workflows/build-desktop.yml` 一起传上去）
2. 进 Actions 标签页，会看到一个新的 **"Build Windows Controller"** 工作流自动跑起来
3. 跑完后 Artifacts 里下载 **DigitalWellbeingController-windows**，解压得到 `DigitalWellbeingController.exe`
4. 这是自带 .NET 运行时打包的单文件 exe，直接双击运行即可，电脑不需要单独装 .NET

### 使用方式

1. 手机端照常打开共享（可以看到局域网地址和配对 PIN）
2. Windows 电脑跟手机连同一个 WiFi，打开 exe
3. 输入手机的 `IP:端口`（比如 `192.168.1.5:8848`）和配对 PIN，点"连接查询"
4. 列表里点某个应用的"限制"按钮即可禁用，或者在下方设置每日总时长上限点"更新"
