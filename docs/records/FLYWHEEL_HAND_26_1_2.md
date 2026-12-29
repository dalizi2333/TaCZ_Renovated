# 26.1.2 第一人称 TML 与 Flywheel 对照

基于 [TaCZ: Renovated 400b986](https://github.com/q14433686-arch/TaCZ_Renovated/tree/400b9864ff898a748a76253ce6c82360733cd59b)，本地分支 `codex/26.1.2-flywheel`。配套 Flywheel 分支为 `26.1.2/gpu-item-vertices`，要求含 `dev.engine_room.flywheel.backend.item.RigidPartMesh` 和 `assets/flywheel/shaders/core/rigid_part_cutout.vsh`。相同版本号的普通发行包不能保证有这两个文件。TaCZ 的构建版本号沿用基线，未发布。

## 复测

使用 Java 25。仅开发探针需要 Node.js 22.2 或更新版本。两个源码目录并排放置，先在 Flywheel 中构建，再在 TaCZ 中运行。非默认目录可传 `-PflywheelJar=<配套 JAR 绝对路径>`。

```powershell
# Flywheel-gpu-item-vertices
.\gradlew.bat :flywheel-common:test :flywheel-neoforge:jar
Set-Location ../TaCZ_Renovated
$neo = '-Pneo_version=26.1.2.126'
.\gradlew.bat build $neo
# 独立客户端，运行时无 Flywheel
.\gradlew.bat runProbe $neo
# 同一套模组，只切换手部提交
.\gradlew.bat runProbe $neo -PwithFlywheel -PprobeEnabled=false -PprobeBackend=tml -PprobeSubdivisions=16 -PprobeMeasure=true
.\gradlew.bat runProbe $neo -PwithFlywheel -PprobeSubdivisions=16 -PprobeMeasure=true
# 冷上传合并，绘制前主动退回原有的分段提交
.\gradlew.bat runProbe $neo -PwithFlywheel -PprobeBackend=ranges -PprobeSubdivisions=4
```

`runProbe` 为独立目录 `run/probe` 准备默认配置，调用[生成器](../../src/probe/make-gear.mjs)生成齿轮，保留每次新建的平坦世界、截图和可选 CSV。关闭开发环境继承的 `@OnlyIn` 弹窗仅作用于该任务。测试类不打入 JAR。计时需保持窗口前台、关闭垂直同步、取消限帧。替换细分数为 1、4、16 可复测三档。要求出现两条 `TACZ_PROBE_SAMPLE` 及最终的 `TACZ_FLYWHEEL_PROBE_PASS`，仅 Gradle 成功不足以验收。详见[探针计数与 API](FLYWHEEL_PROBE_26_1_2.md)和[首次世界加载的组件绑定修正](COMPONENT_BINDING_26_1_2.md)。

上述为仓库任务入口。本机用 Gradle 9.8.1、`-PwithMinecraftSources` 和缓存的 ModDevGradle 2.0.141 及本地编译依赖，覆盖仓库的插件默认版本 2.0.144。独立进程计时通过 Java 参数文件启动同一套开发运行配置，缩短 Windows 命令行。分段回退直接用 Gradle 的 `runProbe` 验证。未验证空缓存环境的依赖下载。

## 适配边界

1. `TaczPolyMeshGunModel#ensureBaked` 继续根据光照档、烘焙代次和格式决定是否重建。首次尝试 `PolyMeshGpuRenderer#tryBakeBatch`。未安装、手动关闭、缺类、光影扩展格式或管线不可用时保留 TML 逐骨骼烘焙。只有可选的 [FlywheelParts](https://github.com/dalizi2333/TaCZ_Renovated/blob/3d71f297d199af2358b504a72341e6060c23622d/src/main/java/com/tacz/guns/compat/meshloader/render/FlywheelParts.java) 直接引用 Flywheel 类型。
2. 用模型实际遍历顺序确定 2 至 128 个刚性部件的顶点区间。共享一个 ENTITY VBO，UV1 在此无 overlay 的受光 cutout 管线中存部件序号。TML 继续求姿态并提供矩阵、纹理、光照、目标及裁剪。Flywheel 每帧写矩阵，按部件序号在顶点着色器中应用。此路径不要求计算着色器。
3. 仅在手部普通受光路径且同纹理、全组有序可见、深度目标有效时合并。部分可见、纹理不同或准备失败时由 TML 按原区间绘制。开始提交后发生异常沿用宿主错误处理，避免重放。资源重载和退出释放共享缓冲，分段引用不重复释放。光照换档仍可能重烘。半透明继续走 collector。[第三人称](FLYWHEEL_WORLD_26_1_2.md)和[工作台](FLYWHEEL_PREVIEW_26_1_2.md)分别处理各自的目标。GUI 仍绘制平面贴图，换肤时更新图集键。
4. 常规客户端装配套 JAR 时自动尝试。用 JVM 参数 `-Dtacz.flywheel.enabled=false` 关闭，开发任务对应 `-PprobeEnabled=false`。这里的基础对照只涵盖三部件固定姿态，多材质动画资产仍需单独验证。

## 第一人称半透明层

原流程在手部 `endBatch()` 之后才绘制 GPU 枪身。加上半透明镜片后，两个客户端都记录到镜片先于不透明枪身绘制。随后绘制的枪身可能覆盖本应透过镜片看到的部分。

现在只有确实提交半透明骨骼的手部批次会在 `renderSolidFeatures` 返回时提前绘制不透明组。原来的收尾钩子保留，已消费的队列为空，不会重复绘制。Iris 开启光影后使用独立的调度器，只有 `HAND_SOLID` 阶段允许提前消费。镜内二次渲染和激活高倍镜深度遮罩的路径继续使用各自的原有时机。

[三附件复测](https://github.com/dalizi2333/Flywheel-AIC/blob/26.1.2/gpu-item-vertices/docs/flywheel-aic-postgres.md#三附件与半透明镜片)用实际索引绘制的顺序验证。B 持未授权原枪时，修复前后都有枪口、握把和固定瞄具，镜片通过深度测试的样本由 1,189 降到 77。此数字只描述这次固定视角的遮挡，不用作性能指标。

## 2026-12-17 本机结果

RTX 3060 Laptop、驱动 621.47，854×480。三档 264、4,224、67,584 顶点在独立 TML 和 Flywheel 合批路径均通过重载前后各 360 帧的计数检查。组件绑定修正后另用独立 TML、同环境关闭与开启合批、强制分段回退各启动一个新世界，均未复现组件未绑定异常。

| 路径 | 每轮冷上传次数 | 每帧 draw | 稳态网格上传 | 修正后复测 |
| --- | ---: | ---: | ---: | --- |
| 独立 TML | 3 | 3 | 0 | 264 顶点，每轮 60 帧 |
| 加载 Flywheel，关闭合批 | 3 | 3 | 0 | 67,584 顶点，每轮 360 帧 |
| 开启合批 | 1 | 1 | 0 | 67,584 顶点，每轮 360 帧 |
| 强制分段回退 | 1 | 3 | 0 | 4,224 顶点，每轮 60 帧 |

最高档同环境重载后的整帧 CPU 中位数由 1.101 ms 变为 1.076 ms，GPU 中位数由 0.508 ms 变为 0.509 ms。目检两条路径及分段回退的重载后截图，齿圈、面板和轴的位置与颜色一致。这组结果支持减少提交次数，尚无法证明整帧加速。

## 调用依据

对照本机 `minecraft-patched-26.1.2.126-sources.jar`、NeoForge 26.1.2.126 事件定义和对应客户端的 `core/entity` 着色器。

| 环节 | 已核对的调用及约束 |
| --- | --- |
| 静态网格 | `ByteBufferBuilder.exactlySized(int)` 和 `reserve(int)`，固定容量时用零长度预留核对写入边界。`BufferBuilder(ByteBufferBuilder, VertexFormat.Mode, VertexFormat)`、`buildOrThrow()`、`MeshData#vertexBuffer()`、`VertexFormat#getOffset(VertexFormatElement)`、`GpuDevice#createBuffer(Supplier<String>, int, ByteBuffer)`。 |
| 管线和矩阵 | `GpuDevice#precompilePipeline(RenderPipeline)`、`CompiledRenderPipeline#isValid()`、`DynamicUniformStorage(String, int, int)`、`writeUniform(T)`、`endFrame()`、`close()`。先准备矩阵和索引，再打开 pass。沿用 `RenderSystem.getDynamicUniforms()`、`getModelViewMatrix()`、`getSequentialBuffer(VertexFormat.Mode)`。 |
| 目标 | `CommandEncoder#createRenderPass(Supplier<String>, GpuTextureView, OptionalInt, GpuTextureView, OptionalDouble)`，两项 clear 值为空。`RenderPass#setPipeline(RenderPipeline)`、`enableScissor(int, int, int, int)`、`RenderSystem.bindDefaultUniforms(RenderPass)`、`RenderPass#setUniform(String, GpuBufferSlice)`、`bindTexture(String, GpuTextureView, GpuSampler)`。 |
| 绘制 | `RenderPass#setVertexBuffer(int, GpuBuffer)`、`setIndexBuffer(GpuBuffer, VertexFormat.IndexType)`、`drawIndexed(int baseVertex, int firstIndex, int indexCount, int instanceCount)`。分段首参为顶点偏移，第二参为零，四边形顶点数按 4 比 6 转成索引数。 |
| 释放 | 在已有 `PreparableReloadListener` 的 `PreparationBarrier#wait(T)` 后由 game executor 调用 `releaseBatches()`。退出通过 `NeoForge.EVENT_BUS` 监听 `GameShuttingDownEvent`。 |

## 服务端会话外观

配套开发 JAR 还需包含 `ClientSkins`、`SkinTextures` 和 `HandTarget`。用 `-PwithFlywheel -PprobeSkins=true -PprobeSubdivisions=16` 启动 `runProbe`。以 `-PprobeEnabled=false -PprobeBackend=tml` 验证不合批时仍能换肤。另加 `-PprobeYsmJar=<路径>` 可以在同一客户端验证两种会话。运行时的 `-Dtacz.flywheel.enabled=false` 只关闭合批。

- 服务端按玩家调用 `SkinUpdate#sendTo(ServerPlayer)`。适配器为 `tacz:display`，目标为内容 ID。基础色和可选图标随同一个递增版本发布。图标缺省时使用基础色。撤销使用更高的版本号并将两图置空。此通道只替换贴图，同一内容 ID 的堆叠共享外观。
- `GunItemRendererWrapper` 在第一人称提交与 GUI 的 `renderSlotTexture` 分别选取基础色和图标。`TaczDynamicItemModel#update` 在 GUI 上调用 `ItemStackRenderState#appendModelIdentityElement(Object)` 写入本次安装的图标标识。绑定按帧切换，断线清除覆盖及网格代次。动态贴图由 Flywheel 管理，图集旧槽由宿主管理。
- 计数依据为 26.1.2.126 的 `GuiItemAtlas#getOrUpdate(TrackingItemStackRenderState)` 成功返回与 `drawToSlot(int, int, boolean, ItemStackRenderState)` 入口。通过 `TrackingItemStackRenderState#getModelIdentity()` 过滤测试齿轮的稳定内容 ID。开发 Mixin 和探针类从发布产物中排除。`ClientPlayerNetworkEvent.LoggingOut` 使 TML 烘焙代次失效，单独的服务端数据包重载不触发此事件。
- 内置服务器对测试包额外执行 `SkinUpdate.CODEC` 的 `RegistryFriendlyByteBuf` 编解码回环，发送版本 2 和过期版本 1，在资源重载前后各核对一次截图及每帧计数。普通模式携带仍生效的外观断开连接，再进入第二个测试世界复用版本 2，最后撤销覆盖。联合测试使用 YSM 内置模板并单独验证 YSM 会话版本。只覆盖本机内置服务器，尚未验证远程专用服。

### 同骨架模型替换

配套 Flywheel 需含 `SkinAsset`、`SkinModelUpdate` 和 `LocalSkinLibrary`。由 Flywheel 工程的 `tools/skin-service/make-mare.mjs` 生成 FWS1，并用 `serve.mjs` 指定该文件启动只读服务。用 `runProbe -PwithFlywheel -PprobeSkins=true -PskinPort=<端口> -PskinDigest=<摘要>`。加 `-PskinAuto=true` 可单独验证进服模式。两种模式都使用默认 1 档并关闭 YSM 联测。

- 内置服核对 `PlayerList#getPlayer(UUID)` 返回的同一连接玩家，再调用 `SkinModelUpdate#sendTo(ServerPlayer)`。手动模式另做一次编解码回环和过期包测试。进服模式由配套 Flywheel 读取服务端配置，使用 `PlayerEvent.PlayerLoggedInEvent` 发送同一个公开样例。
- `ItemSkins.DisplayModel#prepare(Object, String[], int[])` 按本地烘焙的骨骼名匹配全部组，同名部件可有不同的四边形数。部件不符或合批不适用时保留原网格和原手部纹理。图标独立生效。此通道不接收动画、逻辑或自定义着色器。
- 26.1.2.126 实机两种模式各测两次连接，每次重载前后各 60 帧。Mare-io 5,784 顶点在 240 帧中每帧一次手部绘制。每组预热上传两份网格共 6,048 顶点，稳态无网格上传，热栏图标重绘一次。版本 3 撤销后观察到宿主 264 顶点。
