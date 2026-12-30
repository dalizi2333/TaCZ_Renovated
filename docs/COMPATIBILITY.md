# 兼容性

当前版本：`1.2.0+neoforge.26.1.2.R1-hotfix`（2026-12-27 热修；2026-12-28 修复重发；2026-12-29 BURST 第二轮同版本重发）。适用版本：Minecraft 26.1.2 + NeoForge 26.1.2.x（AIC 基线 `26.1.2.126`）+ Java 25。本分支双端均需独立安装提供 `flywheel_aic` 版本 `[1.0.7.4,1.1)` 的 Flywheel-AIC。

> 上游版本说明：1.2.0 R1-hotfix 由 CI 构建/门禁验证，2026-12-28 弹药事务修复在真实 NeoForge 26.1.2.97 的本机 `unitTest` 环境测试过（`AmmoSourceRegistryTest` 6/6、`ScriptManagerTest` 5/5）；上游该轮未新做游戏内/专服/GPU/光影实机，Powah 同包未测。下文较早的实测记录仅说明历史验证范围，当前口径以根 [`README.md`](../README.md) §7 与 GitHub Release 为准。

## 枪包

- 本线按 TaCZ **1.2.0** 核心版本构建：`tacz >=1.1.8` 与 `>=1.2.0` 谓词照常通过；**只写死 `[1.1.8]` 的精确版本约束不再匹配**（1.2.0 内容基线的预期语义）。
- 默认枪包随 jar 附带，首次启动解压到 `游戏目录/tacz/`；旧布局枪包请先备份到 `tacz_backup/` 再执行 `/tacz convert`，转换器不保证修复所有旧脚本/资源差异。
- **Lua 脚本**：本线使用 LuaJ 3.0.1；补回 `string.*` 标准库与字符串方法式调用，通过 Java 25 下独立 Lua 回归（历史 R3 实机确认记录见 [`records/R3_CONFIRMATION_2612_20260907.md`](records/R3_CONFIRMATION_2612_20260907.md)）；未证明与官方 Figura fork 全部行为等价。
- **依赖 `lrtactical` 的内容包**：1.2.0 起内置 **LRTactical 全量模块**（144 类：throwable / melee / detonator / consumable、`flash_shield`、`Backstab` 附魔、`BurnedEffect` / `EffectCureProtection`、屏震、PAL 第三人称动画；同步协议 `lr2`，混合 `lr1` / `lr2` 端不能互解）。原作美术/音频为 All Rights Reserved，按 [`LICENSES/LRTactical-Assets.NOTICE.md`](../LICENSES/LRTactical-Assets.NOTICE.md) 随 jar 附带；本轮未逐项重测 LR 全量，历史记录见 `docs/records/`。
- Minecraft 版本依赖按 `26.1.2` 精确匹配；依赖 Arcana 的内容不受支持。

## 桌面模型库

[tacz-model](DEVELOPMENT.md#桌面模型库) 需要 Java 21 及以上和 Gson。仅处理明文几何中的 `poly_mesh` 部件，不包含枪包资源、游戏配置或动画控制器。NeoForge 模组已包含同一份解析代码，无需把模型库单独放入 mods。

## 可选 mod

> 下表为历史兼容性记录汇总；本轮未新做可选 Mod 运行时矩阵，标为“可用”的条目不代表已在 1.2.0 R1-hotfix 上逐项复测。

| Mod | 状态 | 验证版本 | 说明 |
|---|---|---|---|
| Cloth Config | ✅ 可用 | 26.1.154 | 图形配置界面（T 键 / Mods 菜单）。缺席时 T 键给下载链接，Mods 页显示提示屏 |
| Player Animation Library | 客户端可选 | 上游使用 1.2.5+26.1，本分支实测 1.3.1+mc.26.x | [第三人称持枪、瞄准、射击与换弹](records/FLYWHEEL_ACTIONS_26_1_2.md)，可与 YSM-AIC 一起使用 |
| Controllable | ✅ 可用 | 0.26.0 | 手柄开火/瞄准/换弹按键 |
| Shoulder Surfing Reloaded | ✅ 可用 | 5.0.10 | 越肩视角插件与准星 |
| Iris | ✅ 可用 | — | 光影下的瞄具与第一人称渲染（反射接入，不装则不加载） |
| [Flywheel-AIC](records/FLYWHEEL_INSTALL_26_1_2.md) | 双端必装 | 扩展 ID 1.0.7.4 配套构建（含 `RigidPartMesh`、`ItemSkinInstance` 和[资产接口](records/FLYWHEEL_ASSETS_26_1_2.md)） | [方块枪身](records/FLYWHEEL_WORLD_CUBES_26_1_2.md)支持地面和第三人称的近景高模。[第一人称](records/FLYWHEEL_HAND_26_1_2.md)、[地面与第三人称主手](records/FLYWHEEL_WORLD_26_1_2.md)仅合批 TML 普通 lit cutout 的同纹理完整有序组。[Iris 光影](records/FLYWHEEL_IRIS_26_1_2.md)下手部与世界枪身按骨骼绘制独立网格，半透明层保留宿主。[拾取衔接](records/FLYWHEEL_PICKUP_26_1_2.md)需要世界 GPU 路径和当前模型授权。`tacz:display` 支持基础色、GUI 图标和合批组网格替换。配套 `SkinTextures.installItem` 和 `RigidPartMesh.cutoutBuilder` 分别提供 [FWS2 材质与开镜裁剪](records/FLYWHEEL_S3_26_1_2.md)。[工作台预览](records/FLYWHEEL_PREVIEW_26_1_2.md)已实测配方产物的纯材质和独立不透明网格。[单件标记](records/FLYWHEEL_ITEM_INSTANCE_26_1_2.md)按当前客户端授权独立查找。[共享网格](records/FLYWHEEL_SHARED_MESH_26_1_2.md)要求配套版本对同一资产复用对象。[逐枪外观](records/FLYWHEEL_WARDROBE_26_1_2.md)允许玩家本地选择或按服务器授权自选，断线释放会话外观。`-Dtacz.flywheel.enabled=false` 关闭网格适配。 |
| JEI | ✅ 可用 | 29.29.0.77 | 配方查看 |
| REI | ✅ 可用 | 26.1.2 对应版 | 配方查看 |
| Carry On | ✅ 可用 | — | 搬运枪械工作台等方块 |
| FirstPerson Model | ✅ 可用 | — | 第一人称身体模型共存 |
| ImmediatelyFast | ✅ 无需适配 | — | 26.x 渲染架构下无需集成，装了也不冲突 |
| YSM-AIC | 可选 | `ysm_aic` | [单臂绘制权](records/FLYWHEEL_INSTALL_26_1_2.md)按实际提交确认。枪身由 TaCZ 绘制。旧的外部整枪接管接口另见 [YSM_COMPAT.md](YSM_COMPAT.md)。 |
| Just Zoom | ❌ 不适配 | — | 无上游先例，项目决定不做原创适配 |
| Zoomify | — | — | 26.1 线无 NeoForge 版，无从适配 |
| Accelerated Rendering | — | — | 无 26.1.2 Feature Rendering 版，兼容层禁用 |

「✅ 可用」= 在真实客户端环境通过用户实测（PASS），或为无 GUI 依赖的纯逻辑层。

## 已知问题

- **联机覆盖面**：LAN 与真实专用服务器（生产 jar + 双客户端）已实测通过
  （2026-08-21，R1）；面板服、代理网络、混合服未测试，进度见
  [`DEDICATED_SERVER_TEST.md`](DEDICATED_SERVER_TEST.md) L4 形态矩阵。
- 启动日志中原版 `RecipeManager` 对工作台配方报 `empty ingredients` 警告：无害，
  实际合成走 mod 内部管线。
- 发现新问题请按 [README](../README.md#反馈-bug) 的格式反馈。
