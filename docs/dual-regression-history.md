# 单人与双端物流历史回归清单

适用 GTNH 2.9.1。单人沿用内置服务端，联机自动任务要求客户端和独立服务端均安装兼容版本。无服务端助手只用于验证拒绝启动。下表依据原工程 `CONTINUITY.md`、`docs/next-session.md` 的故障记录和 r18 联机反馈整理。表中的测试名供定位和复跑，不能据此认定每个问题已在两种模式下解决。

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

## 验收边界

- 在仓库根目录给 `GTNH_PACK_ROOT` 设置本地整合包根目录，使用 PowerShell 7 运行 `./build.ps1`。定向复跑示例为 `./build.ps1 -TestName RemoteChainTest,RemoteChestWindowTest,RemoteDispatchTest`。离线夹具覆盖的对象、模拟输入和原生版本各有限定。
- 真实验收按[本机隔离验收手册](local-multiplayer-r18.md)分阶段进行。玩家分别在单人和双端用相同目标、等量库存比较实际扣料、产出、模具与载体返还、暂停和再次开始。记录包哈希、模式、时间、首次提示和两端日志。未复测的项目保留为待验。
- 尤其需要实测双端首次到站不开箱核验、核验后继续执行、压模机真实选槽和搬运、多人同时访问时的权限变化、网络延迟与断线，以及装排液时的客户端帧时间和服务器刻耗时。无完整现场证据时不承诺所有历史问题都不会再现。
