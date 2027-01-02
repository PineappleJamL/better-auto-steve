# Better Auto Steve

Better Auto Steve 是面向 GT New Horizons 2.9.1 的 Minecraft 1.7.10 Forge 模组。它读取当前 NEI 合成树，按玩家配置的仓储、机器和槽位，让角色步行取料、投料和收货。任务保留原配方路线与目标数量。单人世界沿用内置服务端路径，联机自动任务要求客户端和独立服务端安装同一 JAR 并完成握手。当前双端实现待玩家实机验收。

自动任务在原生触及距离内可以隔着方块操作已配置目标。超距时角色会步行靠近，保留碰撞、门和电梯规则，视角由玩家控制。手动选点和开窗仍需视线。机器封面、箱盖、领地、槽位和容量仍可能限制操作。[下载正式版](https://github.com/PineappleJamL/better-auto-steve/releases/latest)。联机请将两端同步升级到同一个版本，本版使用协议 v12。

## 遇到问题

先[搜索已有反馈](https://github.com/PineappleJamL/better-auto-steve/issues?q=is%3Aissue)。同样的问题可以补充到原帖，其他问题请[填写 GitHub Bug 反馈表](https://github.com/PineappleJamL/better-auto-steve/issues/new?template=bug_report.yml)，也可在 [Gitee 问题区](https://gitee.com/duye.xyz/better-auto-steve/issues)反馈。请写明助手和整合包版本、发生时间、操作步骤、预期和实际结果。优先从 `logs/fml-client-latest.log` 或 `logs/latest.log` 截取出错前后约 30 秒。崩溃时可补充 `crash-reports` 中对应的异常和调用栈。涉及界面或槽位时请附截图。公开前请遮盖玩家名、UUID、聊天、服务器地址、本机路径和令牌。不要上传完整存档或启动器配置。

如果已经投料、数量异常或结果待核实，按 Esc 暂停，先核对机器、背包和仓储。重新开始会按当前库存建立新任务，可能再次投料。请保留原记录，在世界副本中复测。

## 使用

1. 先备份世界和配置，在测试副本中安装。关闭游戏后将 JAR 放入该实例的 `mods` 目录，只保留一个版本。单人只需安装客户端。联机还需把同一 JAR 放入服务端的 `mods`。没有兼容协议时仍可连接和查看配置，不能自动执行任务。
2. 打开 NEI 合成树，选择目标和数量，通过“史蒂夫手动合成配置”配置需要执行的步骤。保存不会启动任务。
3. 核对范围，点击“开始自动任务”。联机先核对主树和补料树的已配置仓储及输出，缺少仓储的树仍可使用背包。普通物品和流体由角色走近后交给服务端实际搬运。观察状态面板。按 Esc 暂停自动操作并交还窗口。结果不明时整轮暂停，不自动重发。断线后不自动续跑。

联机后看左上角。显示「双端 · 服务端核验和搬运」才可开始自动任务。握手超时、协议不符或服务器未安装时，按提示核对两端安装，不会回退到仅客户端操作。单人不需要联机握手。

配置「共用收货」时，先在节点选择流体资源，再点「添加流体端口」。左键选 GT 输出仓，在原生界面左键选真实液格，按 Esc 返回世界，再按 Esc 回编辑页。检查坐标，点「保存节点」。双端由服务端核验所有所选流体能否从同一面取出，不需要手动选面。锁液图标不算实体液格。仅查看仓储布局、工作台或电路能力时不再为核验打开窗口。物品、模具和流体需要选槽时仍使用原生界面。

双端协议 v12 由客户端按本轮配置申报盘点范围。服务端逐次核对端口、用途、物理槽、当前领地和原生权限。已加载且可独立核验的仓储和机器在首次连接、重连后均可直接盘点。只复用同一连接、同一位置和实体的有效到站凭据，每次重新读数量。区块未加载时允许走近，不强加载。原生接口无法区分权限与距离时仍可能需要到站，明确拒绝则停止。

主任务和关联补料任务在盘点时会跳过已确认拆除、接口失效或槽数不符的独立仓储。剩余库存足够就继续，确定缺料时会停在原缺料界面，在「已跳过失效仓储」下列出坐标和原因。配置会保留，每次新任务重新检查。区块未加载、权限不明、读取途中状态变化以及机器输入输出异常仍按原规则处理。详见[仓储失效复验步骤](docs/invalid-storage-review.md)。

实际取放、合成和电路操作仍须入距。普通物品、流体、电路及原版工作台、匠魂合成站优先在服务端后台执行。GT 模具或特殊输入槽需要原生窗口核验，成功后自动关闭。工作台请求超出协议容量且尚未派发时才回退原生窗口。未知回执暂停整轮，不自动重发。

单人和双端共用配方库存核算、逐槽用料分配、流体容器选择、工作台空间试排和背包腾位规则。背包满时，先检查能否原位返还或合堆，再考虑把本轮可移动的物品暂存到允许存取的共享仓位。允许从混堆中仅取本轮份额。取液时保留可用载体，未找到安全位置时等待并复查。已确认缺料时停止。权限不明、写入结果未知时不会按缺位重试。

多条配方共用输入仓时，优先执行能用上原液且不等待上游的配方。收货后按当前实物重新核算。只配置过某种液体不会占用整罐。双端缺空容器时，可从授权共享仓按需借用兼容空件。预留、容量和抽取许可仍须核实。工作台只有在确认未写入且背包未变时才尝试重排本批材料。

双端未覆盖单人的全部取料优化。储罐按请求上限抽取，不会为凑整桶额外取液。预取限于当前批次，工作台不会为了试摆改用额外库存或放宽产物身份。详见[双端回归清单](docs/dual-regression-history.md)。

本机隔离验收步骤见 [GTNH 2.9.1 联机手册](docs/local-multiplayer-r18.md)。真实握手、客户端画面和服务器操作仍须手动验收。

手动升级时，请移走旧版 `better-auto-steve-*.jar` 和 `gtnh-walking-assistant-*.jar`，只保留新版 JAR。Forge ID 为 `betterautosteve`。为延续已有世界身份、任务记录和快捷键，保留 `config/gtnhwalking`、世界的 `data/gtnhwalking` 和原按键标识。不要手动改名这些目录。新旧 JAR 不可同时加载。

首次加载旧世界时，Forge 可能在日志中报告缺少旧模组 ID `gtnhwalking`。请先用世界副本核对配置和机器绑定。如果提示缺失方块或物品，停止加载并检查其他模组，不要覆盖原存档。

诊断命令为 `/betterautosteve-scan start|cancel|status`，旧命令 `/gtnhwalking-scan` 仍可使用。报告可能包含本地游戏数据，请勿直接公开。

## 离线构建

使用 Windows、PowerShell 7、JDK 17 或更新版本。准备本地 GTNH 2.9.1，包含 Forge 10.13.4.1614、NEI 2.8.175-GTNH 和原整合包依赖。在仓库根目录执行以下命令，将路径替换为包含 `.minecraft` 的整合包根目录。

```powershell
$env:GTNH_PACK_ROOT = 'D:\Games\GTNH'
.\build.ps1
.\verify-local-api.ps1 -NativeModsDirectory "$env:GTNH_PACK_ROOT\.minecraft\versions\GT New Horizons 2.9.1\mods"
.\src\test\powershell\ProductionPackageTest.ps1
.\src\test\powershell\ProductionPackageTest.ps1 -BrandedProbe
.\src\test\powershell\ProductionPackageTest.ps1 -PreviousRelease
```

默认执行 Java 测试，输出 Java 8 字节码。产物位于 `build/libs/better-auto-steve-0.1.3.jar`。构建不会安装或启动游戏。离线测试不能证明所有机器或实际世界均兼容。

使用 HMCL 3.17.3 或 3.16.3 的独立游戏目录时，可运行 `.\prepare-production-entrypoints.ps1 -PackageDirectory .\build\libs`，生成本机安装和启动入口。生成的清单含本地路径，请勿上传。公开发布包包含 JAR 和 SHA-256 校验文件。

