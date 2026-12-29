# 26.1.2 在 Iris 光影下绘制会话网格

## 从目标到绘制

[宿主](https://github.com/dalizi2333/TaCZ_Renovated/blob/3d71f297d199af2358b504a72341e6060c23622d/src/main/java/com/tacz/guns/compat/meshloader/model/TaczPolyMeshGunModel.java)为当前光照档和格式记录不透明骨骼的遍历顺序。手部和世界分别持有布局。[绘制器](https://github.com/dalizi2333/TaCZ_Renovated/blob/3d71f297d199af2358b504a72341e6060c23622d/src/main/java/com/tacz/guns/compat/meshloader/render/PolyMeshGpuRenderer.java)直到 flush 才用物品目标查当前授权。世界按提交对象隔离。同一组中的目标、贴图、骨骼引用、顺序、数量或格式有一项不符就不接管。半透明骨骼和公开附件保留原路径。没有光照贴图、启用高倍镜孔外裁剪、镜内世界重绘时不走此替换。

[ShaderMesh](https://github.com/dalizi2333/TaCZ_Renovated/blob/3d71f297d199af2358b504a72341e6060c23622d/src/main/java/com/tacz/guns/compat/meshloader/render/ShaderMesh.java)在首次使用时把 FWS1 的部件按宿主顺序写入同一个扩展实体缓冲。按实际顶点格式检查字节数，保留 UV1 的覆盖层和 UV2 的光照值。测试枪在写入资产时反转 Y 轴，上传时相应调整绕序。单色面四个 UV 相同，直接计算切线会退化，因此在同一个调色板纹素内展开一小块 UV，配合最近邻采样。已展开的 UV 保持各角点的映射。

手部和世界各自注册 Iris 管线。Iris 每个 pass 首笔绘制时读取模型视图与法线变换，故按骨骼分别执行 pass，用同一缓冲的不同起点和索引数绘制。每帧只更新变换。常规无光影路径继续使用 Flywheel 的刚性部件合批。[会话缓存](../../src/main/java/com/tacz/guns/client/renderer/item/ItemSkins.java)按资产和布局复用，顶点预算与普通网格共用 128 MiB。撤权、断线、资源重载和宿主布局退休均沿用原引用释放路径。

[工作台](https://github.com/dalizi2333/TaCZ_Renovated/blob/3d71f297d199af2358b504a72341e6060c23622d/src/main/java/com/tacz/guns/compat/meshloader/render/FlywheelParts.java)使用配套 Flywheel 的离屏入口，在世界和阴影阶段之外确认预览目标、深度和普通实体格式。只在能够提交授权网格时跳过配方原枪身。工作台保持独立照明，未增加世界光影后处理。

## 本地接口依据

- ① 26.1.2.126 的 NeoForge patched sources 中，`BufferBuilder(ByteBufferBuilder, VertexFormat.Mode, VertexFormat)` 按指定格式构造，`MeshData.DrawState#format()` 和 `MeshData#vertexBuffer()` 可核对实际布局。使用 `GpuDevice#createBuffer(Supplier<String>, int, ByteBuffer)` 上传。`RenderPass#drawIndexed(int baseVertex, int firstIndex, int indexCount, int instanceCount)` 的第一项是顶点起点。
- ① 同一来源的 `GameRenderer#overlayTexture()` 和 `OverlayTexture#getTextureView()` 提供实体覆盖层，`OverlayTexture.NO_OVERLAY` 为 `pack(0, 10)`。实机将手部和世界管线分开后，Iris 选择的 ENTITIES_CUTOUT 在 `GlCommandEncoder#trySetup` 拒绝缺少 Sampler1 的绘制。世界 pass 必须同时绑定基础色、覆盖层和光照，保留无覆盖层坐标。开发模式的 GL 校验保持开启。
- Iris 1.11.4 本机 JAR 经 `javap -c -p` 核对。MixinBufferBuilder 在世界渲染时扩展 ENTITY 并填充四边形面基底。MixinRenderPipeline 在启用扩展格式时改变管线格式。IrisApiV0Impl 的 `assignPipeline` 按管线注册一次，手部和实体不可复用同一注册。相关背景见[每根骨骼的 pass 生命周期](MESH_GPU_IRIS_PASS_LIFETIME_2612_20260908.md)。
- 配套 Flywheel-AIC 1.0.7 的 `SkinAsset.Part#write(VertexWriter)` 提供局部坐标与 UV，`FlwLibLink.INSTANCE.drawOutsideIris(Runnable)` 负责检查离屏时机并恢复状态。该入口属于配套分支内部接口。

## 联机验收

在 Flywheel-AIC 仓库按 `docs/flywheel-aic-postgres.md` 的“三附件与半透明镜片”准备公开宿主、服务器端 FWS1 和本地 PostgreSQL。两端使用相同 TaCZ。仅 ViewerA 加载 Iris 1.11.4、Sodium 0.9.2 和 Complementary Unbound r5.8.1。ViewerB 保持无光影、无模型授权。均不预装皮肤。使用 JDK 25、NeoForge 26.1.2.126，离线构建时通过本机初始化脚本选用缓存的 ModDevGradle 2.0.141 和编译依赖。版本属性未改动。

在 `-Parts -Instances -Observers -IrisFixture` 的第一阶段，A 自己持标记枪。开启光影后连续五帧使用三个区间、5,784 顶点。最后一帧通过 161,939 个枪身样本、1,292 个镜片样本。关闭光影后连续五帧恢复一次合批，同一授权和槽位均未改变。旧缓冲已关闭。换槽和丢地发生在关闭光影之后。

在 `-Parts -Combined -Workbench -IrisFixture` 联测中，A 持未标记的同款枪，B 持带标记枪。Iris 为两个管线分别匹配 HAND_CUTOUT 和 ENTITIES_CUTOUT。A 看 B 时，三个区间合计 5,784 顶点，步长 56 字节，扩展缓冲只上传一次。A 手中的同款枪仍为 264 顶点。五个视角共 25 帧，GPU 枪身样本每帧 2,671 至 23,932。每帧都有三个附件和一块半透明镜片。镜片有遮挡，五个视角中两个有可见样本。

四次开窗共 17 步。光影开启的两次工作台预览均使用 5,784 顶点，原枪身零顶点，枪身各有 28,186 个样本通过深度测试。每次三件附件和镜片都可见。切换光影、重载资源、服务端撤权均检查了旧缓冲释放。八个阶段结束后，A 共收 6 份枪身及角色模型，B 收到 0 字节受保护数据。两端合计 20 次目录扫描和两份 JFR 写入审计通过。

以上结果限定于普通受光枪身、固定瞄具和测试用调色板。尚未实测光影开启时的掉落物、高倍镜遮罩、镜内世界重绘、其他光影包以及专用 PBR 和物品 ID 映射。工作台采用离屏照明。GPU 样本数反映通过深度测试的片元，可有重叠。
