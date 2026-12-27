# tradepost

Minecraft 1.21.1 / Fabric 的村庄集市模组：蹲下右键钟打开集市，按村做动态定价、收购、汇兑、捐赠与秘宝。

## 构建

需要 JDK 21，以及 Fabric Loader 的 Minecraft 客户端 jar（去掉 Gradle 依赖，直接用 javac）。

```powershell
# 依赖路径都在脚本开头的 param 里，默认值是按本机 PCL2 目录写的，按需改
powershell -NoProfile -ExecutionPolicy Bypass -File .\tools\build-windows.ps1
```

产物：`build\libs\tradepost-0.2.1.jar`

### Jade 支持（可选）

`client/jade/TradepostJadePlugin.java` 需要 Jade 的 API 才能编译。
构建脚本优先读取 `libs/jade-api.jar`，缺少时从 `-Instance` 指向的实例 `mods` 下查找已启用的 Jade 包。运行时可选装 Jade。

## 定价与回归

类别兜底价按物品首次查询计算。加载标签与名称规则后，按配置顺序选中首个有效类别并缓存结果，保留排除规则、黑名单和显式定价优先级。集市展示时再筛选有价商品。玩家进服 100 刻后开始分批读取配方和物品属性，成本迭代在后台执行。服务端接收结果并发布价格、菜酒池和制作深度，随后刷新货架。数据包重载成功时重建，退出世界时清理。

首次定价完成前潜行右键钟，会提前启动分片并提示玩家留在钟旁。价格就绪后每刻最多自动打开一个等待中的面板，每位玩家只保留最近一次点击。打开时会确认玩家、维度、交互距离、钟和当前容器。成交与外部同步查询需要确定价格时会接管剩余计算。

运行 `tools/build-windows.ps1` 时加 `-TestPricing` 可核对单件匹配、禁售过滤、缓存失效、配方价格、制作深度和连续两次进退档的监测生命周期。可用 `-Instance`、`-Libs`、`-LoaderVersion` 和 `-MixinVersion` 指定实例及本地依赖。

### 2026-12-27 16:45 单件查价和退档监测

实测单条配方的属性采集曾耗时约 633 毫秒。查询改用当前物品的注册标识，按需匹配类别，耗时待同整合包复测。9,114 毫秒的卡顿告警发生在服务端线程退出后。现在每次进档从第一次刻心跳开始计时，在服务器准备停止时结束。

客户端版本已通过上述回归，构建 65 份源码、109 个类。`tradepost-0.2.1.jar` 共 402,462 字节，部署后 SHA-256 为 `09f80dc6c6fbeeadfd9e1b21df95b3d61f60b2a16f78ad62bbc0ea4dcfa13cf4`。

### 2026-12-27 进服定价分片

实测扫描 9,090 条配方时，单次分片峰值为 563.178 毫秒。服务端现每读完一条配方就检查 2 毫秒目标，每刻最多取 400 条。单条模组回调会执行到返回，仍可能超过目标。下一轮可对照日志中的 `最慢配方`、单条用时、读取用时和属性采集用时，判断峰值来源。

本次打包通过 `-TestPricing` 离线回归。2026 年 12 月 27 日 14:04:26（北京时间）已在 WAYFARING 客户端替换启用包。回读 SHA-256 为 `59f91ed507f9dffddcd129c96cd29703efe368bf97d6313cb628f90543cd74a6`。

## 配置文件

运行时配置在游戏实例的 `config/tradepost/` 下：

- `market/values.json` —— 手写价（**优先级最高，会盖过黑名单**）
- `market/economy.json` —— 经济数值
- `market/relics/*.json` —— 秘宝池（`price` = 绿宝石直购价，`weight` 同权即等概率）
- `market/blacklist.json` —— 黑名单（本仓库里黑名单在代码 `Banlist.java` 中）

改完 JSON 用 `/tradepost reload`；改代码要重启游戏。

## 许可

（待定）
