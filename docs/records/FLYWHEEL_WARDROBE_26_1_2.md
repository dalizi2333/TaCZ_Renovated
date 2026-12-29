# 逐枪选装与离屏预览

2026-12-30 · Renovated 1.2.0 R1-hotfix · Minecraft 26.1.2 · NeoForge 26.1.2.126 · Java 25

## 玩家操作

安装独立 Flywheel-AIC，核对扩展 ID `flywheel_aic` 版本在 `[1.0.7.1,1.1)`。手持一把枪，输入客户端命令 `/tacz_skins`，或在按键设置中绑定“枪械外观”。服务器给未标记的单件枪分配 UUID。浏览时保留现有瞄具、握把和枪口。左键拖动旋转，滚轮缩放。确认前可以直接关闭窗口取消。选回“原枪”清除这把枪的本地偏好。

本地目录 `config/tacz_aic/skins/<枪命名空间>/<枪路径>/<名称>.png` 允许最大 256 × 256 的 PNG，或使用同名 `.fwskin` 装入带模型的 FWS2。资源包内路径为 `assets/<枪命名空间>/tacz_aic/skins/<枪路径>/<名称>.fwskin`，也可用 PNG。名称相同时以本机配置目录为准。按 F3 + T 重新扫描。文件名指向目标枪 ID，独立网格还要匹配宿主提供的刚性部件。原枪负责半透明层、附件与玩法。玩家确认后才在 `config/tacz_aic/finishes.txt` 保存物品 UUID 和本地路径。服务器资源包不参加本地选项索引。

服务器自选按指定物品或枪型提供目录。列表阶段只拿名称，服务器复核查看者、槽位、物品和选项版本后，才按权限发送模型、显示实装效果。服主强制指定时锁定切换。失效请求不改选项。受保护内容没有本地导出、截图缓存或数据库写入路径。服务器清除与本机恢复为两个独立操作。

## 26.1.2 调用依据

核对开发工作区 NeoForge 26.1.2.126 的合并源码包与 NeoForge 源码。下列调用在本分支的 `compileJava`、`compileProbeJava` 及实际客户端验证。

| 接入点 | 源码与签名依据 |
| --- | --- |
| 激活 | NeoForge `RegisterClientCommandsEvent.getDispatcher()`、`RegisterKeyMappingsEvent.register(KeyMapping)`、`ClientTickEvent.Post`。MC `KeyMapping.consumeClick()`、`Minecraft.setScreen(Screen)`、`Inventory.getSelectedSlot()`、`ItemStack.copy()` |
| GUI | `Screen.init()`、`tick()`、`extractRenderState(GuiGraphicsExtractor,int,int,float)`、`removed()`。按钮走 `Button.builder(Component,OnPress)`。拖动与滚动走 `ContainerEventHandler.mouseDragged(MouseButtonEvent,double,double)` 和 `mouseScrolled(double,double,double,double)` |
| 预览 | `Minecraft.getItemModelResolver()`、`ItemModelResolver.updateForTopItem` 填充既有物品状态。通过 `GuiGraphicsExtractor.submitPictureInPictureRenderState(PictureInPictureRenderState)` 复用工作台的离屏渲染。普通世界网格维持 RGB 写掩码，预览需 `ColorTargetState.DEFAULT` 写 RGBA。核对 `WRITE_COLOR=7`、`WRITE_ALL=15` |
| 索引 | `ResourceManager.listResources(String,Predicate<Identifier>)`、`Resource.source().location().source()` 与 `PackSource.SERVER`、`Resource.open()`。配置目录不跟随符号链接，打开时复查实际根路径 |
| 验证 | `NativeImage.getWidth()`、`getHeight()`、`getPixel(int,int)` 检查自制测试枪的最终合成画面。读像素仅在本地测试源集启用 |

## 复核步骤

1. 运行 `./gradlew check`，用配套后端的 JAR 编译。在隔离的开发游戏目录准备三附件的 `fwprobe:gear` 与本地 `config/tacz_aic/skins/fwprobe/gear/Mare-io.fwskin`。使用配套 Flywheel-AIC 的 `neoforge/src/verification/protected/parts.ps1` 可以准备三附件宿主。不要替换正常玩家目录。
2. 保留这套隔离用输入，依次运行 `./gradlew runProbe -x prepareGearFixture -PprobeWardrobe=Mare-io` 与 `./gradlew runProbe -x prepareGearFixture -PprobeWardrobe=resume:Mare-io`。第二进程以测试编号重新创建同一件物品。两次都检查屏幕与实际绘制，另测换槽、另一把同款枪、资源重载及清除。
3. 服务器选择测试使用配套 Flywheel-AIC 的 `neoforge/src/verification/protected/run.ps1`，指定打包 JAR、原始宿主、测试资产和 `-Wardrobe -Instances -Observers`。对单件用 `-LocalStore SQLite -Tracking`。有授权的 A 操作菜单，无授权的 B 拾取枪。重连、撤权和磁盘审计由脚本断言。

## 实测结果

- 本机从两把未标记的同款枪开始。目标枪安装三件附件。首次进程在应用前完成 240 次预览绘制，切槽回原枪、另一把独立编号、资源重载后回到目标模型。第二进程读回同一编号的偏好，完成 233 次预览，再恢复原枪并确认偏好清空。两次 1080 × 630 画面的中央区域各检出 13,233 个橙金色测试像素。
- SQLite 单件选项经 13 阶段，A 收 5 个模型合计 325,170 字节，清除 3 次。B 收 0 字节。包含越界跟踪、返回、重连、撤权与再次授权。
- PostgreSQL 枪型选项开启 Photon，要求独立网格与 PBR 采样。A 的旧槽位请求被拒绝。地面和 B 手持时均在 A 的画面上测到 5,784 顶点。B 拾取后收到零项菜单。10 阶段 A 收 3 个模型合计 195,102 字节，B 收 0 字节。两轮均核对客户端库、目录内容及 JFR 文件写入。
- SQLite 双宿主与官方 Colorwheel、Iris、Photon 的工作台回归经过 4 个菜单、10 个步骤、8 次独立枪身绘制、3 份 VBO。写入预览目标的可见枪身像素为 8,301 或 13,723。覆盖实际 PIP 输出、换材质、缩放、停启光影、热重载和撤权。角色与枪械共下发给 A 508,458 字节，B 为零。工作台验证配方产物，不在此处给玩家现有的枪分配同款授权。
