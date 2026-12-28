# 26.1.2 第一人称网格探针的 API 核对记录

本记录说明 [FlywheelProbe](../../src/probe/java/com/tacz/guns/probe/FlywheelProbe.java) 与 [ProbeTimer](../../src/probe/java/com/tacz/guns/probe/ProbeTimer.java) 的调用依据和统计口径。参考仓库基线为 `400b986`。开发运行使用 Minecraft 26.1.2、NeoForge 26.1.2.126、Java 25。探针类在构建 JAR 时排除，仅在开发环境且显式传入 `-Dtacz.flywheel.probe=tml|flywheel|ranges` 时启动。`tml` 和 `flywheel` 指定预期结果，实际后端由运行配置选择。`ranges` 强制合批前回退，核对单个共享缓冲的三个区间。

## 场景与判断

- 只在标题界面进入随机名称的全新平坦世界，种子 811。安装独立的 `fwprobe:gear` 开发资源后，以 TaCZ 的第一人称物品路径显示齿轮。三根骨骼共 66 个四边形。每边细分数 `n` 由 `tacz.flywheel.subdivisions` 指定，可选 1、4 或 16。资源须与参数匹配。
- 等待 55 个游戏刻后，逐帧核对手持物身份、第一人称视图和绘制回调。回调仅计入实际完成的手部 draw。每帧要求命中预期后端，合计 `264 × n²` 个四边形顶点，无其他后端 draw，无静态几何重传，无 GL 错误。逐帧汇总 draw 数，记录区间的最小、最大及合计。每轮要求 `tml` 冷上传 3 次、每帧 3 次绘制，`flywheel` 分别为 1 和 1，`ranges` 为 1 和 3。三条路径每轮的预热期均检查上传的顶点数与本档相符。默认模式只测主手。启用 `-PprobeSkins=true` 后同时验证真实热栏的图集查找与重绘。
- 普通模式每轮检查 60 帧，分别在资源重载前后截图。普通模式的成功标志是 `TACZ_FLYWHEEL_PROBE_PASS`，同时保留两份 `TACZ_PROBE_SAMPLE`。会话模式还检查手持与图标的颜色区域，以及断线后在第二个世界复用版本号。颜色检查用于发现空白或旧外观，不判断像素完全相等。具体步骤见[会话外观](FLYWHEEL_HAND_26_1_2.md#服务端会话外观)。
- 可选 `-Dtacz.flywheel.measure=true` 会在以上等待期后再预热 120 帧，随后测量 360 帧。两轮共 720 个样本，输出原始 CSV 和 `TACZ_PROBE_TIMING`。要求窗口有焦点、关闭垂直同步、帧率选项为无限制、分辨率不变。CPU 与 GPU 时间覆盖 `RenderFrameEvent.Pre` 到 `Post` 的画面渲染，包含世界及 HUD 成本。以纳秒为单位，P50、P95 取排序后对应序位。查询按提交顺序异步回收。计时范围外写截图、生成 CSV 和启动重载。性能数据与纯功能验证分开记录。

## 调用依据

Minecraft 签名取自未混淆的 `minecraft-patched-26.1.2.126-sources.jar`。NeoForge 事件定义及派发取自 `neoforge-26.1.2.126-sources.jar` 与上述 patched 源码。FML 和事件总线签名还对照了本地 `loader-11.0.15.jar`、`bus-8.0.5.jar` 的 `javap` 输出。

| 调用场合 | 核对的类和方法 |
| --- | --- |
| 客户端初始化 | `@EventBusSubscriber(modid, value)`、`FMLEnvironment.isProduction()`、`FMLClientSetupEvent` 继承的 `ParallelDispatchEvent#enqueueWork(Runnable)`。向 `NeoForge.EVENT_BUS` 注册 `IEventBus#addListener(Class, Consumer)` 和 `addListener(EventPriority, Class, Consumer)`。 |
| 时序 | `Minecraft#renderFrame(boolean)` 中的 `ClientHooks.fireRenderFramePre(DeltaTracker)` 和 `fireRenderFramePost(DeltaTracker)` 包住 `GameRenderer#render(DeltaTracker, boolean)`。使用 `RenderFrameEvent.Pre` 的 LOWEST 和 `Post` 的 HIGHEST 优先级。`ClientHooks.fireClientTickPost()` 派发 `ClientTickEvent.Post`，`GameShuttingDownEvent` 用于归还计时器和视图设置。 |
| 新世界 | `Minecraft.getInstance()`、`Minecraft#isGameLoadFinished()`、`getOverlay()`、`getLevelSource()`、`createWorldOpenFlows()`、`LevelStorageSource#levelExists(String)`、`LevelSettings.DifficultySettings(Difficulty, boolean, boolean)`、`LevelSettings(String, GameType, DifficultySettings, boolean, WorldDataConfiguration)`、`WorldOptions(long, boolean, boolean)`、`WorldPresets.createFlatWorldDimensions(HolderLookup.Provider)`、`WorldOpenFlows#createFreshLevel(String, LevelSettings, WorldOptions, Function<HolderLookup.Provider, WorldDimensions>, Screen)`。 |
| 服务端发放测试物品 | `Minecraft#getSingleplayerServer()`、`MinecraftServer#getWorldData()`、`WorldData#getLevelName()`、`MinecraftServer#getPlayerList()`、`PlayerList#getPlayer(UUID)`、`Entity#getUUID()`。`MinecraftServer` 继承 `ReentrantBlockableEventLoop`，经 `BlockableEventLoop` 实现 `Executor`。以服务端为 `CompletableFuture.runAsync(Runnable, Executor)` 的执行器，使用 `Avatar#setMainArm(HumanoidArm)`、`LivingEntity#setItemInHand(InteractionHand, ItemStack)`。 |
| 物品核对 | `Identifier.fromNamespaceAndPath(String, String)`、`ItemStack#isEmpty()`、`getItem()`、`LivingEntity#getMainHandItem()`、`getOffhandItem()`、`getMainArm()`。TaCZ 源码依据为 `GunItemBuilder.create()`、`GunItemBuilder#setId(Identifier)`、`build()`、`IGun#getGunId(ItemStack)`。 |
| 视图 | `Entity#setXRot(float)`、`setYRot(float)`、`Options#hideGui`、`Options#getCameraType()`、`setCameraType(CameraType)`、`Minecraft#getToastManager()`、`ToastManager#clear()`。 |
| 绘制 | `PolyMeshGpuRenderer.DrawObserver#drawn(boolean, int)` 和 `uploaded(boolean, int)` 的单位为四边形原始顶点，每 6 个顺序索引对应 4 个原始顶点。按实际渲染器回报，混合命中会使测试失败。`RenderSystem.getDevice()`、`GpuDevice#getRenderer()`、`getVersion()` 记录设备，`GlStateManager._getError()` 检查 GL 状态。 |
| 计时 | `Minecraft#isWindowActive()`、`getWindow()`、`Window#getWidth()`、`getHeight()`、`Minecraft#getFramerateLimitTracker()`、`FramerateLimitTracker#getFramerateLimit()`、`Options#enableVsync()`、`OptionInstance#get()`。`TimerQuery.getInstance()`、`TimerQuery#isRecording()`、`beginProfile()`、`endProfile()`、`TimerQuery.FrameProfile#isDone()`、`get()`、`cancel()`。 |
| 截图与关闭 | `Minecraft#getMainRenderTarget()`、`Screenshot.takeScreenshot(RenderTarget, Consumer<NativeImage>)`、`NativeImage#writeToFile(Path)`、`close()`。等待截图写入后再调用 `Minecraft#reloadResourcePacks()` 并核验其 `CompletableFuture<Void>`，最后调用 `disconnectWithSavingScreen()` 和 `stop()`。 |
