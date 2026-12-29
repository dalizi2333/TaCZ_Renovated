# 26.1.2 掉落物与第三人称主手的会话外观

## 适用范围

- 在[单件标记](FLYWHEEL_ITEM_INSTANCE_26_1_2.md)的基础上，`GROUND`、`THIRD_PERSON_LEFT_HAND` 和 `THIRD_PERSON_RIGHT_HAND` 也按当前观察者的会话解析 `tacz:display`。左右手仍服从 TaCZ 的主手判定。丢弃与拾取只改变物品所在的位置和持有者。观察者能否看到外观，取决于独立的服务端授权。
- 材质包沿用宿主几何并替换基础色。FWS1 包仅在完整有序、同一贴图的普通受光裁切组上一起切换网格和贴图。替换部件按名称匹配。部件数目或名称不匹配、宿主提交顺序不符、目标不一致时保留宿主外观。无授权的已标记实例不借用同款通用包。
- 走世界网格替换需要 `MeshGpuBaking`、`MeshGpuWorld` 和 Flywheel 合批启用。镜内二次渲染、光影、半透明、展示框、GUI 和 collector 回退路径不做世界网格替换。没有模型时仍由宿主提供平面图标。LOD、距离、烘焙预算、世界提交闸门和失败保护仍有效。

## 提交与释放

[模型提交](https://github.com/dalizi2333/TaCZ_Renovated/blob/3d71f297d199af2358b504a72341e6060c23622d/src/main/java/com/tacz/guns/compat/meshloader/model/TaczPolyMeshGunModel.java)为每次绘制创建独立的 `WorldSubmission`。它携带显示上下文和 `ItemSkins.displayKey(stack)`，不保存物品栈。[世界队列](https://github.com/dalizi2333/TaCZ_Renovated/blob/3d71f297d199af2358b504a72341e6060c23622d/src/main/java/com/tacz/guns/compat/meshloader/render/PolyMeshGpuRenderer.java)在按纹理排序前按提交对象身份切分。即使相邻两把枪使用同一模型、纹理、实例键或光照，也不会把一把枪的部分骨骼补进另一把。

[FlywheelParts](https://github.com/dalizi2333/TaCZ_Renovated/blob/3d71f297d199af2358b504a72341e6060c23622d/src/main/java/com/tacz/guns/compat/meshloader/render/FlywheelParts.java)检查批次、骨骼顶点区间、纹理和目标后才准备骨骼矩阵。世界绘制沿用主目标的颜色和深度，不清屏。若整组无法接管，TaCZ 可从同一个宿主顶点缓冲按原区间绘制。绘制开始后发生错误不重放该组。

[ItemSkins.DisplayModel](../../src/main/java/com/tacz/guns/client/renderer/item/ItemSkins.java)分别保存第一人称和世界网格。世界网格依附于各宿主批次的量化光照缓存，`MeshGpuLightCacheSize` 默认每模型 4 档。缓存命中复用顶点缓冲，姿态仍按组更新。已有提交引用的宿主批次被逐出后，在下一帧连同对应替换网格释放。替换、撤权、资源重载和退出都会关闭有关网格。

## 接口证据

- ① 本机 `minecraft-patched-26.1.2.126-sources.jar` 的 `ItemClusterRenderState#extractItemGroupRenderState(Entity, ItemStack, ItemModelResolver)` 传入 `GROUND`。`ArmedEntityRenderState#extractArmedEntityRenderState(LivingEntity, ArmedEntityRenderState, ItemModelResolver, float)` 分别为两臂传入第三人称上下文。[动态物品模型](../../src/main/java/com/tacz/guns/client/renderer/item/TaczDynamicItemModel.java)保存物品副本和上下文，交给 [GunItemRendererWrapper](../../src/main/java/com/tacz/guns/client/renderer/item/GunItemRendererWrapper.java)。
- ① 同一源码的 `FeatureRenderDispatcher#renderSolidFeatures()` 返回点由[现有 Mixin](../../src/main/java/com/tacz/guns/mixin/client/FeatureRenderDispatcherMixin.java)消费世界队列。`RenderTarget#getColorTextureView()` 与 `getDepthTextureView()` 提供主目标附件。配套 Flywheel 的 `RigidPartMesh.pipeline()` 使用 `LESS_THAN_OR_EQUAL` 并启用深度写入。
- 对照配套 Flywheel 的 `RigidPartMesh#prepare(long, Matrix4fc[])` 及 ① `DynamicUniformStorage#writeUniform(T)`、`#endFrame()`。同帧各组先写自己的矩阵切片再提交绘制，扩容保留旧环形缓冲，跨帧才轮转。
- 对本地模组 JAR 执行 `javap` 核对 `PolyMeshGpuRenderer.DrawObserver`。默认方法 `worldDrawn(ItemDisplayContext, Identifier, boolean, int)` 在世界组成功提交后报告目标、是否换网格及索引前顶点数。它本身不判定像素是否可见。`worldUploaded(Identifier, GpuBuffer, int)` 仅报告新建的世界替换网格。观察者不负责关闭借用的缓冲。

## 验证范围

- JDK 25、NeoForge 26.1.2.126、配套 Flywheel JAR 下执行根工程 `build`。模组 JAR 未打包开发探针或 Flywheel 类。
- 使用模组 JAR 中的 `ItemSkins` 和配套 Flywheel 的 `SkinAsset.decode(byte[])`，在独立 JVM 用桩对象替代游戏与 GPU。交错使用手部和两个不同宿主批次 350 轮，检查每个相容批次仅建一次，部件不匹配时不上传。分别验证宿主淘汰、手部重烘、撤权、重载、断线和可选依赖缺失的行为。此检查不测实际 GPU 开销。
- 本机专服与两个独立客户端实测同一标记枪。A 有权，B 无权。丢到地上后，A 的 `GROUND` 绘制为 5,784 顶点的 Mare-io，B 为 264 顶点的 `fwprobe:gear`。B 拾取并选中后，A 的第三人称世界绘制仍为 5,784 顶点，B 自己的第一人称绘制为 264。A 在这两段共上传一次世界替换网格，B 全程为零。同场未标记枪绘制为 264 顶点。
- 第二轮对世界绘制增加 `GL_SAMPLES_PASSED` 查询。掉落物验收帧，A 与 B 的 `GROUND` 分别有 5,094 和 3,603 个采样通过。B 拾取并选中后，A 看到的 `THIRD_PERSON_RIGHT_HAND` Mare-io 有 2,961 个采样通过。A 从首次授权到 B 拾取共收到一份模型。这些计数说明对应绘制在测试视角有采样通过深度等测试，不能据此判定所有视角下的遮挡或贴图细节。
