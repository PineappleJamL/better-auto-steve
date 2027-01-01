# 单人与双端物流历史回归清单

适用 GTNH 2.9.1。单人沿用内置服务端，联机自动任务要求客户端和独立服务端均安装兼容版本。无服务端助手只用于验证拒绝启动。下表依据原工程 `CONTINUITY.md`、`docs/next-session.md` 的故障记录和 r18 联机反馈整理。表中的测试名供定位和复跑，不能据此认定每个问题已在两种模式下解决。

## r18 v12 流体槽选中反馈修复

双端「共用收货」能绑定真实流体输出格，但选中时只更新了提示文字。通用选择器此前只对物品槽绘制绿色。现在按当前原生主面板中的实体液罐对应控件绘制绿色，选中时不依赖鼠标停留。再次点击取消后即隐藏。锁液图标、其他罐和无法确认位置的界面不会显示绿色。旧绑定状态与提示文字一致。

协议仍为 `bas-stock-v12`。只修改双端共用收货的选中反馈，单人、绑定核验、退出、保存和执行逻辑保持原样。没有向世界发出任务。验证记录见下文，手动复测按[本机联机手册](local-multiplayer-r18.md)第一节进行。

JDK 21 严格编译和全部 534 个离线测试入口通过。流体槽回归包含 44 项检查，涵盖选中、取消、旧绑定、两种原生窗口布局、重排、遮挡及锁液虚槽。配方语料 289,895 行、484 项检查通过。精确版 API 核验 310 项，1258 个 Java 8 类与编译结果一致。和旧 v12 比较，只有 6 个客户端类的字节码变化。用 r18 的 Java 17.0.16 加载新包，5 个定向测试入口通过。Windows 无法创建符号链接，相应测试分支未执行。

r18 新包 SHA256 为 70F515DAA6425605EE413A52CEC3960490B0A085AAB630878DDF4BEDAADF574F。旧交付包 646213CF 已备份，两端旧包升级夹具通过。客户端安装与启动入口预检通过。服务端入口通过依赖核验后因旧服运行被互斥锁拦截，尚未验证停服后的真实启动。两端实际仍安装 646213CF。未启动游戏、修改存档或执行旧任务。标准输出仓的实际高亮、透明键盘层及帧耗时仍待玩家确认。

离线证据见 build/v12-slot-full.log、build/v12-slot-api.log、build/v12-slot-java17.log、build/v12-slot-upgrade.log 以及三个入口的 build/v12-slot-*.cmd.log。

## 2027-01-01　r18 协议 v12 的执行差异复核

### 本次受阻

v11 把「其它配方也配置了这种液体」当成了「这份实物已被其它配方预留」。批次尚未核算完就在构造候选时退出，所以监控显示已确认 0 次操作。2027-01-01 01:17:23 的隔离服存档快照中，维度 180 的 `(25,66,26)` 有 8,000 mB 氢气，`(25,65,26)` 未见存液。同一物理仓同时绑定氧气、氢气、硫酸、盐酸和氯化铁。另一次 v10 任务的第 759 笔仍只有写前记录，存档快照不能证明旧动作成功或失败。旧记录保留，不重发。

只读加载两份实际书签配置，测试时把氢气配方排在最后，给对应节点设置 1,000 mB 可抵扣量。按共用输入仓规则，`b5b89f` 的顺序从 7、2、13、1、15 变为 15、7、2、13、1，`fcc6d7` 从 6、1、12、0、14 变为 14、6、1、12、0。核对前后文件哈希一致。这里验证配置解析和排序，不代表已经在世界里完成整树生产。单人此前按实际预留判断，缺少本轮补充的共用输入优先规则。

### 本轮核对的 12 类差异

| 序号 | 路径 | v12 行为与主要回归 |
| --- | --- | --- |
| 1 | 共用输入罐 | 先按物理罐和实际抵扣排序，再按整树及补料分支预留排除冲突。收齐后定向重读，服务端只更新本轮新证据。见 RemoteDisplacedInputTest、RemoteProtocolTest。 |
| 2 | 固定容量载体换装 | 已有整件不能直接投尾量时，核实接收件和守恒，换装与注液分别确认。见 FluidCarrierPlanTest、BackpackFluidExchangeTest、RemoteReceiptTest。 |
| 3 | 借用空件 | 仅在授权共享仓借一件兼容空载体，按原生试装、标签和整件预留复核。拒绝或无路的复查仓不会挡住后续仓。见 RemoteScheduleTest、ServerFluidTransferTest。 |
| 4 | 分仓腾位 | 8 件可拆为 4 加 4 分存，每次按实收更新库存，私人和预留份额受保护。见 RemoteSpaceYieldTest。 |
| 5 | 过滤仓位 | 明确零写入后复核仓位，换下一种可存物品。未知不重试。见 RemoteSpaceYieldTest、RemoteBackpackTest。 |
| 6 | 来源变空 | 服务端确认零搬运、背包完整和原槽变化后，整链仍够才换物品来源。见 RemoteScheduleTest。 |
| 7 | 共享仓无路 | 仅在导航已穷尽安全路线、松键且尚未派发时跳过普通物品仓。移除同仓证据后复核全链。见 RemoteScheduleTest、RemoteSpaceYieldTest。 |
| 8 | 投前清理输出 | 核实本批普通或共用输出位置、绑定容量、实物及最终预留，旧输出不计本批产量。异液有未释放份额时保留。见 RemoteOutputParityTest、OutputTankReadTest。 |
| 9 | 普通输出候选 | 普通收货和共用收货对照原配方和保存的候选，禁止把无关实物当作已达标。见 RemoteOutputParityTest。 |
| 10 | 工作台重排 | 原生试摆明确错配，且零写入、背包未变、回执已落盘后，才可试同一批已分配材料的合法摆法。见 RemoteBenchParityTest、ServerCraftTest。 |
| 11 | 等待与收货 | 取料或收货缺容器、缺位时保留批次和机器锁。无在途动作后轮询其它已启动批次，不启动新批或重复投料。见 RemoteSpaceYieldTest。 |
| 12 | 减少重复往返 | 同批物品、同料分槽和整件装液容器按冻结需求优先同仓合取，按每笔最新背包重新计算。见 RemoteBatchPickupTest、SerialRouteWorldPortTest。 |

### 验证范围和剩余差异

单人和双端共享 `InputTankRules`、`BatchPickup`、`RecipeOutputSources`、`BackpackSpace`、`FluidCarrierPlan` 及已有的原生换装、工作台候选搜索规则。双端另有网络协议、批次许可、服务端回执和写前记录。12 类是本轮核对范围，不能据此推断已消除全部行为差异。

- 双端按请求上限从储液罐取液，不为零头额外抽整桶后换装。预取限当前批次，储罐抽液仍按入口核实，未跨批合并取料。
- 工作台重排不新增额外库存候选，不接受仅外观相似的产物。超长请求转原生窗口后，一旦有点击就不能按未写入重排。
- 多个液源可互相替代且无法证明本批必取份额时，保留其它预留。明确拒绝、回执不完整、领地或区块状态变化仍可能导致停止或到站核验。

### 最终包验证

源码 `fe74db7` 用 JDK 21 严格编译，534 个测试入口通过。单人执行 4,273 项检查通过。配方语料 289,895 行、484 项检查通过。GTNH 2.9.1 本地实际发行包核对 303 项 API，1,258 个 Java 8 类，未嵌入依赖。Windows 无法创建符号链接，7 处分支未执行。

使用 r18 的 Java 17.0.16 直接加载交付 JAR，复跑 8 个测试入口、两份实际路线排序，以及满包 8 次 1,000 mB 注液的同步与分片夹具。两种路径空单元都从 116 变为 124。网络批次编解码夹具中，原液目标未满足时保留原罐 1,300 mB，仅抵扣 1,000 mB，目标已够且无预留时首个动作为取回旧液。上述均为离线验证。

协议 `bas-stock-v12` 交付包 SHA256 为 `646213CF607E8E1F8085178E6297E97CA93A63BE2E8DD45D69A5D833FEBC738A`。已备份 v11 交付包并绑定新版。升级夹具通过。三个入口的 `-CheckOnly` 均通过启动依赖核验，随后因客户端和服务端正在运行触发保护，退出码均为 1。未绕过运行锁。客户端及服务端实际安装仍为 v11 的 `E271E3AE`。

手动验收见[本机联机手册](local-multiplayer-r18.md)。先核实旧记录，再用可接受实际消耗的小任务对照。没有安装、启动实例或修改存档。

## 2027-01-01　r18 协议 v11 的满包返还与执行对齐

v10 在盘点后向机器注入 8,000 mB 氯气时受阻。确认前态为 36 格满包、56 和 60 个空单元、8 个氯气单元。旧逻辑没有把兼容空单元堆中的 12 个空位计入拆栈返还。旧任务两端最后一条注液只有写前记录，不能据此判断成功或失败。升级前后均不可自动重发。

在隔离 Java 17 进程中，用同一份 36 格夹具分别加载 v10 和 v11 交付包。v10 的同步准备和单人分片准备都在首次写入前报告「背包缺少容器返还或余液的可用槽位」。这说明旧版单人也有同类缺陷。夹具只能复现这类错误，不能替代旧世界第 759 笔的真实回执。

- `GenericFluidTransferTest` 在同步与分片准备下分别完成 8 次 1,000 mB 联合事务，核对 116 至 124 个空单元、同种标签、原生拒绝、首写后变化及日志回放。新请求仅在排空拆栈返还到已有空载体堆时使用 schema 4，旧记录按原版本读取。
- `FluidCarrierPlanTest`、`SerialFluidCombinationTest`、`ServerFluidTransferTest` 核对取液、注液、尾量、预留、唯一可用载体和真实缺位。仅写前确认缺位时允许返回 `NO_SPACE`，必须带完整背包。未知结果、权限拒绝、缺料及数量不匹配均不能作为腾位许可。
- `BackpackLedgerTest`、`RemoteBackpackTest`、`RemoteReceiptTest` 和 `ServerMoveTest` 覆盖部分暂存、混堆归属、一次性载体、模具归还、已投等待、空仓复查和拒绝后换位。单人和双端确认消耗一次性载体后，都会扣除已消耗的私人份额，避免本轮随后取得的同种物品被误判为私人原件。只读复查耗尽安全路径且已松键时可跳过该候选。手动接管和世界变化仍停止。
- `RemoteBatchParityTest`、`RemoteSupplyParityTest`、`SerialRouteWorldPortTest` 对照共享库存试算、逐槽分配、上游顺序、后续投入暂存和缺料即停。`WorkbenchAdapterTest`、`ServerCraftTest`、`RemoteActionsTest` 覆盖九格退料、工具返还、产物和写前空间判断。
- 绑定和升级只面向 r18 隔离实例。两端使用 `bas-stock-v11`，旧包按哈希备份。手动操作与现场限制见[验收步骤](local-multiplayer-r18.md)。

v11 交付包的同步、分片两项对照均通过。两条路径各完成 8 次 1,000 mB 注液，空单元合计从 116 变为 124。夹具调用真实搬运代码，使用模拟库存与液罐。最终源码 `a05a289` 在 JDK 21 严格编译下通过 530 个测试入口，含单人执行 4,273 项检查，以及 289,895 行配方语料的 484 项检查。GTNH 2.9.1 本地发行包核对 303 项 API、1,246 个 Java 8 类。Windows 未能创建符号链接，相关分支未执行。

交付包 SHA256 为 `E271E3AECC29F3A829E446E2F4A57F83CF971D9D1D1B2F6E4800B6DCD8E7E4BD`。已备份旧交付包并绑定 v11，升级夹具通过。`Install-Client.cmd`、`Start-Dual.cmd`、`Start-Client.cmd` 的 `-CheckOnly` 退出码均为 0，均识别到需升级，运行环境为 Java 17.0.16。交付时两端实际安装仍是 v10，未启动游戏、改动存档或重发旧动作。

## 2026-12-31　r18 协议 v10 的配置核验

v9 双端在「共用收货」中点选标准 GT 流体输出仓，报告「无法核实所选方向的原生液格」。当本次配置的 MUI2 键盘隔离层位于主面板上方时，旧联机核验从顶层搜索液格，导致同步容器实际持有的真实液罐被遗漏。原生单人配置按底层液罐身份核验。新实现保留实际点击的遮挡、方向与虚槽检查，关窗后由服务端确认。

- `NativeFluidSlotTest` 对照真实输出仓、锁液虚槽、覆盖层与错误方向。`RemoteFluidReadTest` 验证 1 至 32 种流体同面可取、自动选面、空仓、异液、终验撤权和回执边界。实际 GT 5.09.54.275 图形界面待玩家验收。
- `RemoteConfigProbeTest`、`RemoteOpeningTest`、`RemoteProtocolTest` 和 `RemoteStockAccessTest` 覆盖同会话窗口、真实对象、撤销、迟到回执、关窗后失败不发布、仓储 50 格边界和新任务隔离。`SerialRecipeCapacityTest` 验证同槽候选等待回执时不会被跳过。新选择仍须真实命中，已绑定面核对候选容量时按真实距离判断。
- `RemoteLayoutReadTest` 和 `RemoteConfigurationTest` 验证双箱、4096 槽、物理槽和访问面交集。普通布局只传结构，串行绑定另外传结构上限；实际搬运时仍需重验。`RemoteCapabilityReadTest` 只返回服务端物品、流体、工作台能力和失败原因。催化剂仍使用原生输入范围和真实槽位。虚拟电路配置只读，运行时按节点设置。
- `tools/test-r18-upgrade.ps1` 验证双端旧包升级、备份及缺回归记录时拒绝绑定。v9 的 `AD841314` 可以直接升级。两端必须匹配 `bas-stock-v10`。首轮按[手动步骤](local-multiplayer-r18.md)只测配置。

离线验证使用同一份 GT 输出仓与 MUI2 同步表夹具，调用两版的 `RemoteConfiguration.capture`。v9 交付包复现上述报错，v10 连续 100 次保留真实液格，仅有锁液虚槽时拒绝。此项只验证窗口核验路径，未代替游戏内点选与保存。单人的 `NativeFluidSlot` 和 `NativeContainerConfigurationClient` 原有 16 和 69 个方法字节码对照一致。

v10 交付包 SHA256 为 `840D02563FDB257EA8FA9DFFBA7CF94695E0B86E91CF656A0E4BB346A90ED369`。529 个测试入口通过，配方语料 289895 行、484 项检查通过，核对 303 项 API 和 1242 个 Java 8 类。当前 Windows 环境不能创建符号链接，7 项相关分支未运行。r18 安装、启动服务端、启动客户端三个入口均通过 `-CheckOnly`，未安装或启动。两端旧包仍为 v9。

## 2026-12-31　r18 协议 v9 的远程盘点和后台合成

v8 实际双端 `19874F63` 的最新客户端记录有 37 对写前与确认，最后在 `(10,64,19)` 合成 32612 一件。v8 的盘点依赖本连接现场证据，执行中复核模具和原输入槽又主动要求到站。工作台使用了可见的原生窗口。v9 的游戏验收见[双端步骤](local-multiplayer-r18.md)。

- `RemoteScope` 按客户端本轮配置申报物品槽、模具槽、旧输入和流体用途。服务端检查每次查询属于已完整接收的本轮范围，并独立检查现实权限。配置文件在客户端，服务端不能独立证明玩家曾在界面逐槽选择。清单不产生搬运许可。
- `RemoteStockAccessTest`、`RemoteProtocolTest` 和 `RemoteSupplyParityTest` 覆盖首次读取、重连、双箱两半、区块、现场凭据、权限撤销、4 树 16 配方 3 链接的实际盘点范围。上一轮的物理引用不能阻塞新任务，同轮换块或回调中撤权时不发布结果。
- 未知接口只在到站证据和本次原生权限均有效时复用凭据。JABBA 1.5.25 的 `StorageLocal.func_70301_a` 调用 `func_70296_d`，读取可能刷新内部状态，保留到站核实。抽屉控制器不能用远端投影替代物理来源。GT 实体模具槽保留原生窗口权限检查，普通旧输入后台清理后复核数量与身份。
- `ServerCraftTest`、`WorkbenchAdapterTest`、`RemoteBenchParityTest` 和 `RemoteReceiptTest` 覆盖原版与匠魂工作站、旧料退回、原生结果、返还、背包和写前记录。服务器拒绝或回执未知不回退开窗重试。手动配置和仅客户端联机限制保持。
- `tools/test-r18-upgrade.ps1` 用隔离夹具检查含 v8 在内的旧包识别、备份和升级。旧服仍在线时保留实例锁，安装和启动由玩家执行。

## 2026-12-31　r18 协议 v8 与隔墙操作

旧包 `F8E81FA6` 在维度 180 的 `(8,66,19)` 槽 12 取料时停在合成 4/12。执行记录 `remote-1911c952-6409-4950-b01e-ffb4730f8d97.jsonl` 有 14 次确认，没有下一次取料的写前记录。旧提示不能区分遮挡和超距。再次启动前先按[现场说明](local-multiplayer-r18.md)核对投入、待收和背包。

- `InteractionReachTest`、`ConfigurationClientTest`、`TaskRuntimeHostTest` 区分自动距离、手动射线，覆盖超距、目标卸载、回调移位及权限面。
- `BoundedWalkingNavigatorTest`、`SegmentedWalkingTest`、`ElevatorNavigationTest` 覆盖入距松键、安全落脚、允许开窗的远面、门和电梯收尾。移动仍遵守碰撞。
- `RemoteOpeningTest`、`RemoteWindowTest`、`RemoteChestWindowTest`、`NativeConfigurationWindowTest` 覆盖开窗用途、双箱和原生权限。两端 v8 配套，未授权不得开窗。
- `RemoteScheduleTest` 核对等价物品、流体、收货端口就近选择。`SerialRouteWorldPortTest` 核对已知模具来源和无提示时的仓储顺序。位置提示仅排序，到站重新核验。保留同轮写前记录、未知不重发和新任务隔离。
- 以上均为离线覆盖范围。实机由玩家验收，尚未测量步行距离或耗时改善。

## 2026-12-31　r18 双端协议 v7 与单人流程对照

### 中断现场

联机两端均为 `5989146D`。客户端记录在 `build/test-instance-r18/client/config/gtnhwalking/servers/6decd7b6-0ba4-313f-9bd8-9e4d707a65c2/remote-8f938e26-44a1-4281-a8c6-b5c829c0015f.jsonl`。13:30:06 的任务在维度 180 先把 GT 元物品 32351 装到 `(21,64,20)` 槽 6，之后两次取料、两次投料、一次设电路，在 `(21,64,20)` 和 `(15,64,20)` 槽 7 分别收 2 件。第 9 笔 RETURN 仅有 INTENT。截图为空手开窗提示，与旧版 RemoteWindow 的快捷栏前置条件一致。该条件来自联机开窗路径。单人 GT 原生开窗没有这条额外前置条件。未由日志推断模具最终位置，旧任务绝不能自动补发。

### 离线验证与交付

源码提交 `3e51478`，本次 JAR 的 SHA256 为 `F8E81FA6B53163BFE886BB2B3C2A7A813AFB7A698E67AD8368F600EBF0283AA4`。GTNH 2.9.1、Forge 1614、NEI 2.8.175-GTNH、JDK 17.0.16。严格 Java 8 编译通过，524 个测试入口与全部测试源逐一匹配。配方语料 289895 行，484 项检查。核验发行版 303 个 API 成员、1224 个 Java 8 类，JAR 内各类与编译结果一致。旧包的 1203 个类中 1063 个字节码相同。Windows 无法创建符号链接，7 处相关子检查未执行。升级夹具核验 23 个绑定测试及旧包备份替换。未操作游戏，未验证真实网络、机器界面、玩家并发和帧时间。不可据此承诺单人零回归。

构建与验收证据见 `build/align-release.log`、`build/align-native-release.log`、`build/align-bytecode.json`、`build/align-upgrade2.log`。变更范围可用 `git diff --name-status b1ce2a2 3e51478` 查看。安装和启动按[本轮手册](local-multiplayer-r18.md)操作。

### 本次更改和回归入口

| 环节 | 双端行为及仍保留的边界 | 代表性源码与回归 |
| --- | --- | --- |
| 盘点与绑定 | 先复核世界、端口和权限。仅在本连接已现场核准的实物仍有效、已加载且可读时远程读取新库存。双箱检查两半。换块、卸载、重连或证据不足需重新走近。既不缓存可写许可，也不强加载 | RemoteStockServer、RemoteBinding、BindingScan、TaskRuntimeHost，RemoteStockAccessTest、RemoteBindingTest |
| 空手提示与模具 | 快捷栏已满时，对已核验的 GT、工作台、箱子、漏斗等走服务端原生开窗，保留距离、交互事件、所有权及窗口核验。预装抵扣，退还按本批件数。其它已保存配方的旧模具须复核原槽、原面、身份和实量。无授权不取 | RemoteOpening、NativeConfigurationWindow、RemoteWindow、RemoteActions，RemoteOpeningTest、RemoteMoldSwapTest |
| 缺料和换轮 | 继续复用单人缺料报告、链接编辑和监控。原树 5fb9a3b6 覆盖 4 树、16 配方、3 链接，机器编解码另核 14 个配方、7 个模具绑定。已确定缺料立即停止，未知不算空。开工前撤销前轮机器权限、再查背包，若持续变化最多重算 3 次。旧日志留存 | RemoteRun、RemoteSchedule、RemoteReportStock、RemoteTaskMonitor，RemoteSupplyParityTest、RemoteShortageUiTest、RemoteMachineTest |
| 并行机器与电路 | 服务端据实际 GT 结构判断同机及共享总线，跨连接占用时等待。按节点设置和清空虚拟电路，投料前检查编号，逐笔核投入位置、身份、余额及回执。Esc 撤销独立于容量 128 的普通队列，换维度、重生、退出清理本连接授权 | RemoteMachine、RemoteMachineRoute、MachineGuard、MachineIsolation、ServerVirtualCircuit，RemoteMachineTest、MachineIsolationTest、RemoteStockAccessTest |
| 普通输入与深库存 | 普通槽用真实提取权限，GT 基础机器实体输入按核实的原生窗口。清槽终读检查原槽和背包，不把清槽许可当仓储权限。外部深库存允许大于 64，背包仍限原生单栈。无法证明下层来源的控制器投影须直接绑定实体抽屉 | ServerStockReader、GenericInventoryPort、TransferObservation、WorkbenchTransaction，ServerItemTransferTest、TransferObservationTest、DeepDrawerNativeTest |
| 流体 | 原位液只抵扣已绑定入口。可取异液按同树、原罐、容量、分罐证据和预留核算。已存 1300 mB、需求 1000 mB 时，另一分支仅可用 300 mB。先取 400 mB 后按剩余 900 mB 核实，再取 600 mB。重查不继承旧证据 | RemoteDisplacedInputs、RemoteScheduleStock、ServerFluidTransfer，RemoteDisplacedInputTest、ChainStockTest、ServerFluidTransferTest |
| 工作台和背包 | 九格分配保留工具身份、磨损和返还检查。模具退回须单格装下，临时腾位只移动本轮确认、未预留的任务份额。只有服务端明确尚未写入且完整背包已复核，才改用下一授权仓位。未知结果不重发 | RemoteCraft、RemoteBackpack、RemoteMove、ServerMoveJournal，RemoteBenchParityTest、RemoteBackpackTest、ServerMoveTest、RemoteReceiptTest |

仍有差异。首次远读不保证免走近。未核实的窗口激活方式仍可能要求空手。不同机器共用同一罐且归属不明时会停止。双端导航按当前目标逐站运行，工作台原生结果不符时停止。协议 v7 要求两端同版，旧协议及仅客户端联机不自动执行。以下历次记录保留当时包号与验证范围。

## 两种模式都要保留的行为

| 历史场景 | 核验要点 | 相关离线入口 |
| --- | --- | --- |
| 原第 18 组电路板树打不开，重排后木粉或熔融玻璃丢失 | 逐槽核原生来源和用量。重排、删后补回不串书签或存档 | `OriginalTreeReplayTest`、`NeiActualBookmarkRegroupTest`、`SerialWorldCopyTest` |
| 第 27、33、51 组换候选、重复分支、改目标 | 沿 NEI 路线重算缺量，保持原有物理槽授权。相同存量不重复分配 | `FormalGroup27Test`、`FormalGroup33Test`、`FormalGroup51Test`、`SerialRecipeSlotCandidatePlanTest` |
| 从箱子、背包、机器进入树后按钮无效，配置失效 | 等原窗口和光标确认，避免重复关闭。修复原节点只复核，保存不启动 | `ConfigurationContainerHandoffTest`、`TreeWindowTransactionsTest`、`BindingReviewTest` |
| 材料充足仍巡回，链接缺料或共享仓储重复计算 | 足量目标直接完成，补料只走已选链接。缺料指出实际缺口，未核实与空库存分开 | `TaskRuntimeLogisticsScanEfficiencyTest`、`ChainPreflightTest`、`ChainStorageSearchTest`、`RemoteScheduleTest` |
| 旧任务、迟到回调影响新一轮 | 先撤旧执行权。新任务按本次请求、已保存配置和实物重算。旧证据保留，本轮未知动作不重发 | `SerialFreshStartHostTest`、`TaskRuntimeContextRecoveryTest`、`RemoteDispatchTest` |
| 背包跨刻变化、空间不足或错用单向槽 | 写前复核当前实物，保留私人份额、容量和守恒。收货无位可停，已投批次不得重投 | `GenericFluidLateBackpackTest`、`BackpackSpaceTest`、`BackpackRetrievalTest`、`ParallelBackpackLedgerTest` |
| 共享端口残留、并行分支重复投料或归还透镜 | 按物理位置核旧输入和实收。独立机器可并行，同槽只归还本轮实际借用量 | `SerialInputCleanupPlanTest`、`ParallelRotationTest`、`CatalystLedgerTest`、`SerialCatalystSwapTest` |
| GT 无主机器显示 Player、分批投料后材料归一化 | 盘点前核真实所有权，不能触发认领。仅允许服务端复现且同槽等量的归一化结果，按实物余量续投 | `GenericInventoryVirtualNativeTest`、`RemoteFeedCandidatesTest`、`ServerItemTransferTest` |
| 压模机可达却打不开，催化剂槽误拒或认错 | 不转视角，保留真实触及与遮挡。两版 ModularUI 配置只接受本机对应的真实输入槽 | `InteractionReachTest`、`NativeCatalystSlotTest`、`RemoteCatalystWindowTest` |
| 编程电路局部保存受阻、清除旧电路后误停 | 电路按节点顺序设置并核实。保存不执行，跨刻确认不能重复写 | `SerialCircuitLocalSaveTest`、`AutomaticCircuitTest`、`GtVirtualCircuitPollingTest` |
| 共用输出漏收、候选产物只查第一槽 | 遍历授权槽和合法身份，按实际收到的物品或流体结算。概率副产物不提前当作库存 | `SerialBatchCollectionTest`、`SerialCandidateOutputTest`、`SerialSharedFluidReceiptTest`、`RemoteScheduleTest` |
| 盐酸 12,000 mB 搜索超限、错罐、余液丢失 | 核对目标罐、原生装排量及返还空间。注液后只合并可堆叠空载体 | `FluidOutputRecoveryTest`、`GenericFluidTransferTest`、`EmptyFluidCarrierMergeTest`、`ServerFluidTransferTest` |
| 工作台重绑、匠魂合成站、工具返还 | 复查配方、真实九格与工具磨损，未知结果不补点 | `CraftingStationNativeTest`、`SerialWorkbenchCandidateTest`、`WorkbenchTransactionTest` |
| 双箱两半、抽屉投影或多面重复记账 | 按实物去重。访问方向、领地、私有库存、双箱配对均须重新核对 | `DoubleChestNativeOrderTest`、`DeepDrawerNativeTest`、`AutomaticAccessRuntimeTest`、`ServerItemTransferTest` |
| 远站、楼梯、门、电梯卡住，暂停后输入残留 | 真实走到可操作范围，保留视角。Esc 释放控制，失焦设置在结束时恢复 | `SegmentedWalkingTest`、`NativeWalkingDoorTest`、`ElevatorNavigationTest`、`BackgroundTaskFocusTest` |
| 大书签和装排液卡顿，面板不能定位阻塞 | 限制扫描、确认与日志开销。核对当前动作、目标、最近结果和等待原因 | `NeiBookmarkIncrementalTest`、`SerialFluidBatchPerformanceTest`、`SerialRouteTimingTest`、`TaskStatusPanelTest` |

## 双端专项

| 场景 | 核验要点 | 相关离线入口 |
| --- | --- | --- |
| 服务端缺失、握手超时、断线换服再回单人 | 明示无法启动联机任务，不降级自动执行。旧连接的回执、窗口和控制权不得带入新世界 | `RemoteReceiptTest`、`TaskRuntimeHostRemoteLifecycleTest` |
| 主树或补料树没有独立仓储，错误提示身份不一致 | 无仓储也可核背包，不扩大许可。真正的跨服、跨账号、跨维度引用仍拒绝 | `RemoteChainTest`、`RemoteScheduleTest` |
| 大型箱子已打开，任务不推进 | 普通盘点与搬运无需开箱。配置时分清同步副本与真实双箱，核对两半及槽序 | `RemoteChestWindowTest`、`DoubleChestBindingTest`、`TransferObservationTest` |
| 区块卸载、断线、错槽或回执超限 | 不强加载，不以未知当零。必须先记写前记录，再核对本次回执和实际背包。结果不明时停止 | `RemoteProtocolTest`、`ServerStockReaderTest`、`RemoteDispatchTest`、`ServerMoveTest`、`RemoteReceiptTest`、`TransferObservationTest` |

## 2026-12-31 双端相对单人的复核

旧包 `94FDC61E` 的远程窗口把点击面存为端口面。玩家原树为 7 个配方、18 个节点、5 处模具绑定。维度 180 的 `(19,64,20)` 是 GT 524，主面 3，朝向字段为 2。发行版 GT 5.09.54.275 的 `MTEBasicMachine.isLiquidInput` 禁止从主面注入。旧包盘点固定读面 3，失败后只给通用 UNKNOWN。日志没有保留具体异常栈。已按相同条件离线复现，无法由此推断每次 UNKNOWN 的原因。

| 路径 | 已核对的行为与回归 |
| --- | --- |
| 流体 | 优先核原有效面，拒绝时复用单人的实体输入格选面，搬运前复核实际方向、罐序和内容。整罐仓储按同一底层储液对象去重。输出已有目标液但无可抽面时停止。见 `ServerStockReaderTest`、`ServerFluidTransferTest` |
| 物品和模具 | 机器在同一物理槽内尝试合法面。普通仓储仍按原授权，模具输入不作为来源。取齐原料后再到站核对模具。见 `ServerItemAccessTest`、`ServerItemTransferTest`、`RemoteScheduleTest` |
| 调度和窗口 | 先核背包目标，收齐在途批次后重算。部分排液容器按件取用。结果点击前核九格、产物落格及已知工具和容器返还空间。见 `RemoteScheduleTest`、`RemoteActionsTest`、`RemoteWindowTest` |
| 回执和移动 | 物品拆栈前记录实选两端槽及前态。超时保留撤销目标。门按本连接开门归属处理，电梯核服务端坐标，暂停和断线重试释放按键。见 `ServerMoveTest`、`RemoteReceiptTest`、`RemoteWalkingTest`、`LegacyElevatorInputTest` |

保留差异及限制。联机只在服务端核验真实访问面，不改写旧存档。未经授权的异液不自动抽走。模具现场复核与投料分两次请求，仍可能遇到并发变化。工作台通过原生窗口操作，无法完全预演耐久和未声明返还，不能证明可合堆时保守预留。电路仍依赖 MUI2 窗口回执。单人配置路线 `SerialRouteWorldPort.collectAll()` 对配方使用整批收货，不能把超过最低门槛的全部收货一概判为超取。实际服的网络延迟、同步落盘成本和复杂模组界面需实测。

### 本轮离线证据

以 `bc96c23` 为基线。源码至 `3055dd5`，交付 JAR 的 SHA256 为 `1A09C8029B93E51A30D6C200A87BE705B3EF4CFD16E037279191F40CF25CF7AE`。严格编译和全量离线入口从 509 个增至 511 个，语料 289895 行、484 项检查，发行版 API 303 项，Java 8 类从 1189 个增至 1195 个。Windows 不能创建符号链接，基线和本次均有 7 处子检查未执行。原树只读解析和构造盘点请求前后，配置 SHA256 均为 `ED79F6F56843BE9E1948BEFAC696F622DF3557B827DFBDFAC0196CDEF44FE19E`。该检查没有连接世界或执行搬运。

对比编译结果，原有 1094 个类完全相同，无删除。变化仅在联机相关类、专服适配器及共享的 `TaskRuntimeHost` 和内部类。使用 `javap -p -c` 归一化常量池引用编号后，运行器及内部类的 613 个方法中仅 `startRemoteRoute`、`prepareLegacyElevatorInput`、`clientTick`、`stopRemoteContext` 有变化。单人配方计算、原生库存和流体事务、导航器本身及路线执行器未改。比较范围不包含运行时模组交互。报告位于 `build/parity-{baseline,final,native,tree,edge,upgrade}.log`、`build/parity-bytecode.json` 和 `build/parity-host.json`。

## 2026-12-31　原树补料与普通仓储中的储液设备

在 `1A09C802` 上，双端启动把任务日志所在的目录传给补料读取器，三条链接全部查无配置。对相同文件使用单人的 `stationDirectory(worldKey)` 后，三条均有匹配且无配置错误。实际接线由 `TaskRuntimeHostRemoteLifecycleTest` 检查，日志仍写原目录。无需复制配置、放宽身份校验或删除旧记录。

`RemoteSupplyParityTest` 每次从 `src/test/fixtures/r18-supply` 载入脱敏的 4 棵树和共享仓储。核对全部 16 个配方、3 条补料链接、主树 18 个节点和 5 处模具。使用保存的书签选材与离线库存回执。原配置的超级缸登记在普通容器中，旧联机只查显式储液清单，实测该夹具误报缺 144 mB 熔融橡胶。现在按单人的流体需求判断、仓储登记和机器排除规则探测。授权的超级缸回报 40464 mB 时只算一次，其他材料足量可推进到首个待写动作。仅有 1 个 Electrum 锭且无替代品时，预检报告缺 7 个，未发起写操作。夹具不模拟 NEI 界面、全部替代品、实际机器加工或联网搬运。

协议 v5 标记普通仓储的可选流体探测。已核准的普通箱没有流体能力时可跳过，明确储罐和机器仍须核实。区块未加载时先走近核验，不能当作空库存或主动加载。测试包括 `RemoteProtocolTest`、`ServerStockReaderTest` 和 `ServerMoveTest`。旧客户端或旧专服须一起升级。

开发者发布 r18 时，完整构建记录包 SHA256 和逐项成功的入口。`tools/prepare-test-client.ps1 -Action Bind` 核对本包与构建记录，拒绝跳过测试、哈希不符、缺少单人或双端必测入口。定向测试不能代替完整构建。玩家安装与启动仍只依赖已绑定的包和隔离运行环境。`tools/test-r18-upgrade.ps1` 在临时目录验证拒绝路径、旧包升级、备份及未知包保护。

最终包 SHA256 为 `D638A0A928214BF79143B2E7BD3FB0507096AC87576B61010F30BF747D9EDEFC`。与 `fbc95fc` 相比，1195 个类中 1174 个完全相同，无增删。归一化反汇编对比 `TaskRuntimeHost` 和内部类的 613 个方法，仅 `startRemoteRoute` 变化。另把 `ChainStorageSearch` 原有的流体需求判断提取为两种模式共用的方法，单人仍传入原访问集合。两种模式共 512 个离线入口通过，289895 行语料完成 484 项检查，发行版 API 303 项，Java 8 字节码。Windows 上 7 处符号链接子检查因权限未运行。报告位于 `build/supply-final.log`、`build/supply-native.log`、`build/supply-folder-final.log`、`build/supply-upgrade-final.log`、`build/supply-bytecode.json` 和 `build/supply-host.json`。实机结果待玩家确认。

## 2026-12-31　以单人现行流程为准的整单停机复核

从 `82ec33c` 的 `D638A0A9` 升级。维度 180 的存档快照、授权仓储、输出槽及玩家背包与截图相符。原树需要 8 个 Electrum 锭（`gregtech:gt.metaitem.01:11303`），只见 1 个，没有足量中间产物或已保存的替代绑定。缺 7 个、已确认 0 次操作符合该快照。快照不能代表之后的实时库存。原树配置文件 SHA256 仍为 `ED79F6F56843BE9E1948BEFAC696F622DF3557B827DFBDFAC0196CDEF44FE19E`。

| 环节 | 本轮判断和限制 | 离线证据 |
| --- | --- | --- |
| 整树预检和回执 | 主树、补料树共用候选和实物扣量。部分搬运、上游已投、并行分支及工作台实际九格回执均核对后续占用。确认缺料即停整单，包含排队收货。未收到的新库存变化无法预知 | `RemoteScheduleTest`、`RemoteBatchParityTest`、`RemoteSupplyParityTest` |
| 取料与模具 | 只采纳已配置的机器产物。仓储与机器重叠时按同一物理槽计一次，非匹配物品须另有原仓储授权。先扣除原料和保留成品，再给模具分配候选，优先满足候选少的槽。未知权限不放行 | `ConfiguredOutputStockTest`、`RemoteScheduleTest`、`RemoteCatalystWindowTest` |
| 流体与容器 | 复用整件与内部液体互斥、工具预留和分支账本。144 mB 门槛下实测 1000 mB 可由固定 1000 mB 容器收取。只对实证零写入且同液增长的收液复查一次，不扩大投液许可 | `ChainStockTest`、`RemoteBatchParityTest`、`ServerFluidTransferTest` |
| 工作台 | 共用原生返还预览，检查工具损耗、书签保证返还下限及多堆空间。合成结果与返还最终回执须一致 | `RemoteActionsTest`、`WorkbenchAdapterTest`、`WorkbenchTransactionTest` |
| 概率副产物 | 仅单人规划器已明确允许的主树正常批次可顺带收取。钢已足不再为灰投料，没有灰则在核实后停止 | `SerialRecipeStockIntegrationTest` 两种模式共用同一夹具 |
| 移动和异常 | 核实际眼高、世界、合法触及范围，异常链有界。联机仍以服务端授权、确认和写前记录为准 | `RemoteWalkingTest`、`TaskRuntimeHostRemoteLifecycleTest`、`RemoteDispatchTest` |

联机协议 v6 在准备和提交中绑定至多 36 项背包整件保留，服务端写前按实有数量排除已预留的容器。仅装客户端或协议不一致不能执行联机任务。配置和书签不迁移。

本轮主要文件按职责列出，完整变更从 `82ec33c` 比对。

- 共用规则见 `SerialRouteWorldPort`、`WorkbenchAdapter`、`WorkbenchStockRules`、`CarrierAllocation`、`ChainStock`、`RecipeOutputSources`、`SupplyMaterial`、`CatalystPreflight`。保留单人调度和事务，抽出原有计算。
- 双端执行见 `RemoteSchedule`、`RemoteSchedulePlan`、`RemoteScheduleStock`、`RemoteScheduleBatch`、`RemoteActions`、`RemoteRun`、`RemoteOp`。网络和服务端见 `RemoteProtocolClient`、`RemoteProtocol`、`RemoteStockServer`、`ServerFluidTransfer`。
- 升级与绑定见 `tools/prepare-test-client.ps1`、`tools/prepare-test-server.ps1`、`tools/test-r18-upgrade.ps1`。新增及扩充的测试包括表内场景和 `RemoteProtocolTest` 的消息往返、数量边界、重复身份及准备与提交不一致。

交付 JAR SHA256 为 `1362D91AC280E8EEC8FF07D9B553E3C5D064035576AFD7D4ECAF2B97B3E6013F`。Java 8 严格编译，513 个离线入口通过，语料 289895 行、484 项检查，发行版 API 303 项。旧版 1195 个类，新版 1200 个，其中 1135 个类的字节码完全相同。单人入口及配方计算内核不变，共用规则涉及单人适配代码。Windows 未能创建符号链接，7 处子检查未执行。报告见 `build/flow-final.log`、`build/flow-native.log`、`build/flow-upgrade.log`、`build/flow-bytecode.json`。临时升级夹具验证 13 个必测入口及两端旧包备份。玩家实机待验。

## 2026-12-31　原树缺料报告和合成监控

截图对应的 `1362D91A` 两端版本一致。此前 `RemoteSupplyParityTest` 只要求异常文本包含缺量，无法证明玩家可见报告。此轮从 `c58780e` 开始，保留协议 v6 和原有单人界面。两端仍需安装助手。

| 阶段 | 已核验的行为 | 主要文件与回归 |
| --- | --- | --- |
| 启动与预检 | 只在本轮首批回执齐全、写入前进入单人的任务链预检。原树 4 棵、16 配方、3 链接，1 个锭时报告需要 8 个、缺 7 个，32 个时放行首个待写动作。报告和 NEI 对象只进本地界面 | `RemoteRun`、`TaskRuntimeHost`、`ChainPreflight`、`RemoteReportStock`、`RemoteSupplyParityTest`、`RemoteShortageUiTest` |
| 查看、修改和重查 | 复用 `ChainReportDialog` 和用料编辑器。可选书签不自动取得执行权限。仅本次不写盘，保存比较原路线，重查清空旧盘点，取消和过期输入不能启动动作 | `RemoteChain`、`RemoteSchedulePlan`、`RemoteChainTest`、`ChainReportDialogTest` |
| 缺料与未知 | 盘点后来源被取空，零搬运回执先核全链和本批。确有短缺给出明细，库存仍够则保留搬运故障。只读明确拒绝会阻止写入，专用输出槽按依赖判断影响，未核实或未知回执不能当作空槽 | `RemoteScheduleStock`、`RemoteSchedule`、`RemoteScheduleBatch`、`RemoteReportStockTest`、`RemoteBatchParityTest`、`RemoteReceiptTest` |
| 监控、暂停和完成 | 使用单人材料格和进度。以已核实计划和收货回执更新，空收货不增加完成量。后续分支重新规划时才计入。暂停保留只读结果，下一轮重新盘点 | `RemoteTaskMonitor`、`TaskMonitorView`、`TaskRunInputLock`、`RemoteTaskMonitorTest`、`TaskMonitorViewTest`、`TaskRunInputLockRemoteTest` |

交付包 SHA256 为 `5989146D79FF20725A178E01FE4DAFBD9309AF8A797006F8A18EC7467552F2F9`。严格编译通过 516 个测试入口，289895 行配方语料、484 项检查，发行版 API 303 项。共 1203 个 Java 8 类，前版 1200 个类中有 1130 个字节码相同。Windows 无法创建符号链接，7 处子检查未执行。升级入口 `tools/prepare-test-client.ps1`、`tools/prepare-test-server.ps1` 和 `tools/test-r18-upgrade.ps1` 已覆盖 `1362D91A` 备份升级及 15 项绑定检查。证据见 `build/ui-final.log`、`build/ui-native.log`、`build/ui-bytecode.json`、`build/ui-upgrade.log`。尚未实机核验图标、点击、网络延迟和机器运行。

## 验收边界

- 在仓库根目录给 `GTNH_PACK_ROOT` 设置本地整合包根目录，使用 PowerShell 7 运行 `./build.ps1`。定向复跑示例为 `./build.ps1 -TestName RemoteChainTest,RemoteChestWindowTest,RemoteDispatchTest`。离线夹具覆盖的对象、模拟输入和原生版本各有限定。
- 真实验收按[本机隔离验收手册](local-multiplayer-r18.md)分阶段进行。玩家分别在单人和双端用相同目标、等量库存比较实际扣料、产出、模具与载体返还、暂停和再次开始。记录包哈希、模式、时间、首次提示和两端日志。未复测的项目保留为待验。
- 尤其需要实测双端首次到站不开箱核验、核验后继续执行、压模机真实选槽和搬运、多人同时访问时的权限变化、网络延迟与断线，以及装排液时的客户端帧时间和服务器刻耗时。无完整现场证据时不承诺所有历史问题都不会再现。
