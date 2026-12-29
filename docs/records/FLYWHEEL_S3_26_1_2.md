# 26.1.2 授权枪械的改装、瞄准和图标

本次在 NeoForge 26.1.2.126、Java 25、Flywheel-AIC 1.0.7 的本机专服上验证。编译使用本机缓存的 ModDevGradle 2.0.141，仓库的版本属性保持原值。测试对象是同一型号的普通枪和带独立实例标记的枪。只有 A 获授权，B 可以持枪、改装和归还零件。服务端使用回环 PostgreSQL，两端只安装公开的齿轮宿主和测试附件。

## 接入范围

- [FlywheelParts](https://github.com/dalizi2333/TaCZ_Renovated/blob/3d71f297d199af2358b504a72341e6060c23622d/src/main/java/com/tacz/guns/compat/meshloader/render/FlywheelParts.java) 在开启高倍镜时给刚性部件着色器配上已有的孔外裁剪片元程序。提交前取得这一帧的世界、目镜两张深度视图。若视图不完整，普通合批仍使用授权几何。旧 Flywheel 缺少材质变体接口时让 TaCZ 自行处理瞄具。
- [PolyMeshGpuRenderer](https://github.com/dalizi2333/TaCZ_Renovated/blob/3d71f297d199af2358b504a72341e6060c23622d/src/main/java/com/tacz/guns/compat/meshloader/render/PolyMeshGpuRenderer.java) 在半透明手部之前提交已完成遮罩的枪身。普通渲染让宽、窄视野共享静态顶点，各自提交当前姿态。Iris 仍按骨骼走扩展顶点格式。镜片、准星、照门和附件属于公开宿主。测试沿用原有的拾取粒子与退回逻辑。
- [ItemSkins](../../src/main/java/com/tacz/guns/client/renderer/item/ItemSkins.java) 初始化时检查配套 API。只有完整接收器声明 FWS2，使用同一份资产安装调色板、图标、法线及材质图。普通渲染取底色，光影程序决定 PBR 效果。能力声明与模型授权互相独立。
- [TaczDynamicItemModel](../../src/main/java/com/tacz/guns/client/renderer/item/TaczDynamicItemModel.java) 给附魔图标增加稳定的模型身份元素。[GunItemRendererWrapper](../../src/main/java/com/tacz/guns/client/renderer/item/GunItemRendererWrapper.java) 将同一平面图标提交给原版闪光层，由等深测试裁去透明区。枪身高模不参与热栏重绘。此改动只增加 GUI 图标闪光，没有给 TaCZ 的三维枪身或附件增加新闪光材质。

## API 依据

游戏 API 对照本机 NeoForge 26.1.2.126 的 `minecraft-patched-26.1.2.126-sources.jar`（①）。

- `CuboidItemModelWrapper#update` 对 `ItemStack#hasFoil()` 为真的物品同时调用 `ItemStackRenderState#setAnimated()` 和 `appendModelIdentityElement(Object)`。只设置动画标记不能区分同一帧出现的普通图标和附魔图标。
- `GuiItemAtlas#getOrUpdate(TrackingItemStackRenderState)` 使用模型身份和动画标记分配槽。其 `drawToSlot(int, int, boolean, ItemStackRenderState)` 准备颜色、深度及裁剪区。静态命中跳过绘制，`DynamicAtlasAllocator#endFrame()` 释放动态槽。
- `SubmitNodeCollector#order(int)` 返回 `OrderedSubmitNodeCollector`，其 `submitCustomGeometry(PoseStack, RenderType, SubmitNodeCollector.CustomGeometryRenderer)` 保留提交时的姿态。原版 `ItemFeatureRenderer#getFoilRenderType(RenderType, boolean)` 选择闪光类型，`RenderPipelines.GLINT` 使用 `CompareOp.EQUAL`，关闭深度写入。
- `RenderPipeline.Builder#withSampler(String)` 和 `RenderPass#bindTexture(String, GpuTextureView, GpuSampler)` 对应管线声明与当次提交。视图取自本仓库 `ScopePipRenderState#worldDepthViewFor(ScopeDepthCopyState.DepthHandle)` 和 `apertureDepthViewFor(ScopeDepthCopyState.DepthHandle)`，均可能返回空。
- 配套 Flywheel-AIC 的本地源码和编译构件提供 `RigidPartMesh#cutoutBuilder(Identifier, Identifier)`、`ClientSkins.Receiver#supportsItemMaterials()` 和 `SkinTextures#installItem(SkinUpdate, SkinAsset)`。能力检查只在初始化时进行。材质槽由 Flywheel 管理，TaCZ 没有新增 Iris 私有字段依赖。

## 实机记录

在对应 Flywheel-AIC 的 `neoforge/src/verification/protected/run.ps1` 中使用 `-Instances -Observers -Parts -Refit -Optics`，资产由 `tools/skin-service/make-mare.mjs` 加 `--pbr` 生成。A 使用光影时加 `-IrisFixture` 和 `-RequirePbrSamplers`。光影包分别配置 LabPBR，B 沿用无光影路径。

| A 的配置 | A 持标记枪开镜，孔内样本 | A 持普通枪看 B，孔内样本 | 交接连续帧 | A 回退或空白 |
| --- | ---: | ---: | ---: | ---: |
| 无 Iris | 34,969 | 30,394 | 仅查稳定阶段 | 未连续计数 |
| Iris 1.11.4、Sodium 0.9.2、Complementary Unbound r5.8.1 | 34,782 | 33,672 | 1,106 | 0 |
| Iris 1.11.4、Sodium 0.9.2、Photon v1.4 | 34,225 | 34,225 | 1,104 | 0 |

每次开镜要求连续五帧满足四倍放大、窄视角世界重绘、深度差开孔面积与实际合成采样数一致、准星在孔内有像素改变且孔外零变化。表内为各段最后一帧。看向 B 时，主视野和镜内都提交了 5,784 个授权顶点。开光影时每个视野分三个骨骼区间，手持、地面、他人主手和镜内的实际程序均绑定当次授权的法线和材质图。样本数会随瞄准姿态改变。

B 用正常改装菜单依次卸握把、换制退器、装回握把、卸制退器、装回原枪口，再关窗。含打开菜单共七个检查点，每端每步稳定五帧。期间模型版本、已上传的枪身和图标身份保持一致。收起、再亮枪、撤权和再授权继续经过同一套可见性检查。A 共收到三份 65,034 字节的模型，B 收到零份。两轮光影对照中，B 各有 13 帧处于原版换手动作，未绘制该枪。独立的旧接收器对照中，已给 B 授权，服务端仍未给缺少 FWS2 能力的 B 发送模型。

真实 HUD 同屏提交普通和附魔副本。A 有授权时使用四种图标键，撤权时回到两个。B 使用两个宿主键。A 看 B 再亮枪或再授权时，静态标记图标重绘一次，随后五帧复用，附魔图标逐帧重绘。未测试所有枪包、自定义瞄准脚本或其他着色器对金属和发光的最终调色。
