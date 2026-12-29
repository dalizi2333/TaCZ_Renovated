# 26.1.2 枪械工作台的授权材质与网格预览

## 预览对象与回退

[工作台](../../src/main/java/com/tacz/guns/client/gui/GunSmithTableScreen.java)左侧旋转展示的是选中配方的产物。产物带单件标记时只查该件，未标记时按枪械内容 ID 查询。手持枪的单件授权不会转给同款配方。未安装配套 Flywheel 或未获授权时继续显示原枪。

工作台每帧创建 `GunPreviewRenderState.WorkbenchItem`。这个类型标记将预览与同样使用 `FIXED` 的世界物品展示框隔开。[动态物品模型](../../src/main/java/com/tacz/guns/client/renderer/item/TaczDynamicItemModel.java)只在工作台提取当前绑定的[目标、安装身份和种类](../../src/main/java/com/tacz/guns/client/renderer/item/WorkbenchMaterial.java)。待绘制命令不持有受保护的纹理或网格。

提交时[再次核对](../../src/main/java/com/tacz/guns/client/renderer/item/ItemSkins.java)目标、安装身份和绑定种类。目标按值比较，安装身份按引用比较。撤权、换绑、断线重连后，即使修订号或纹理名被复用，旧预览也只绘制原枪。下一帧重新提取。纯材质只换宿主基础色，独立网格只有整组成功匹配时才使用配套材质。

[画中画路径](https://github.com/dalizi2333/TaCZ_Renovated/blob/3d71f297d199af2358b504a72341e6060c23622d/src/main/java/com/tacz/guns/compat/meshloader/render/FlywheelParts.java)保留原有 `FIXED` 定位、缩放、旋转、正交投影和裁剪。当前颜色和深度必须来自同一个离屏面板。按可见骨骼遍历顺序匹配全部不透明部件，满亮网格直接在此面板绘制。原有方块、附件和半透明层仍由宿主提交，使用宿主纹理。禁用 GPU、运行 Iris 光影包、预算不足或部件不匹配时，沿用原枪绘制。

预览只在宿主模型上保留部件名、变换矩阵和一个缓存键。替代网格由会话按资产和键共享，计入与手部、世界相同的 128 MiB 预算。切换配方或关闭工作台不会重复烘焙同一绑定，也不会占用世界光照档的缓存槽。撤权、断线、资源重载或模型替换释放相关引用。重载保留会话授权，首次重绘按新宿主布局创建网格。

## 接口证据

① 本地 `build/moddev/artifacts/minecraft-patched-26.1.2.126-sources.jar` 的未混淆源码。

- `ItemStackRenderState` 可继承。`ItemModelResolver#updateForTopItem(ItemStackRenderState, ItemStack, ItemDisplayContext, Level, ItemOwner, int)` 清空并更新传入的对象，保留工作台的类型标记。
- `ItemStackRenderState.LayerRenderState#setupSpecialModel(SpecialModelRenderer<T>, T)` 同时保存渲染器与参数。`ItemStackRenderState#submit(PoseStack, SubmitNodeCollector, int, int, int)` 按层提交，特殊模型层直接调用 `SpecialModelRenderer#submit(T, PoseStack, SubmitNodeCollector, int, int, boolean, int)`。
- `PictureInPictureRenderer#textureIsReadyToBlit(T)` 默认返回 false。工作台沿用该行为，经 `renderToTexture(T, PoseStack)` 逐帧绘制。

本仓库与配套 Flywheel 源码。

- `GunSmithTableScreen#renderLeftModel(GuiGraphicsExtractor, GunSmithTableRecipe)` 读取 `recipe.getOutput()`。已注册的 `GunPreviewRenderer#renderToTexture(GunPreviewRenderState, PoseStack)` 调用该物品状态的 `submit`。`AnimateGeoItemRenderer#render(ItemStack, ItemDisplayContext, PoseStack, SubmitNodeCollector, int, int)` 对 `FIXED` 直接转交 `renderByItem`。
- 配套 Flywheel 的 `dev.engine_room.flywheel.api.skin.SkinTextures#replace(SkinUpdate)` 每次安装创建新对象作为 `Binding#iconIdentity()`，纹理槽可以回收。`SkinTextures#get(Identifier)` 返回该目标当前绑定或 null。`Binding#base()` 是模型使用的基础色贴图。

## 离线回归

在仓库根目录使用 JDK 25 执行[独立测试](../../tests/workbench-preview/WorkbenchMaterialTest.java)。

```sh
javac -d build/workbench-check src/main/java/com/tacz/guns/client/renderer/item/WorkbenchMaterial.java tests/workbench-preview/WorkbenchMaterialTest.java
java -cp build/workbench-check com.tacz.guns.client.renderer.item.WorkbenchMaterialTest
```

输出 `Workbench material checks passed`。覆盖物品副本、不同实例、单件与内容键隔离、撤权、安装令牌更换、纹理名复用、下一次提取、网格身份核对与材质回退。

## 游戏内复测

在 Flywheel-AIC 的 `26.1.2/gpu-item-vertices` 分支按[混合版本与预览复测](https://github.com/dalizi2333/Flywheel-AIC/blob/26.1.2/gpu-item-vertices/docs/flywheel-aic-postgres.md#混合版本与预览复测)运行 `-Combined -Workbench`。本机测试用 JDK 25、NeoForge 26.1.2.126 和 ModDevGradle 2.0.141，后两项由本机构建覆盖，未修改项目默认版本。

专服为 A 三次打开完整工作台。A 的探针暂时替换内存中的配方列表，使用真实按钮选择普通产物、测试标记产物和 B 持枪的副本。三种纯色材质由探针注入，独立网格由服务端下发。提取后撤除临时绑定时只画原枪的 264 个顶点。选中获授权产物时独立绘制 5,784 个顶点，原枪提交数为零。实测检查画中画颜色、深度、绑定纹理和通过深度测试的样本，关窗再开和缩放复用同一顶点缓冲。

重载资源后旧缓冲已关闭，原有授权仍生效。再次打开工作台时上传新缓冲，下一帧复用，服务端撤权后新缓冲关闭。重载会重新烘焙 `TaczDynamicItemModel`，物品栏图标检查只允许缓存键中的该对象在重载时更换一次。测试没有放置或点击方块、同步测试配方、合成物品或操作物品展示框。

## 三附件与光影

[配套探针](https://github.com/dalizi2333/Flywheel-AIC/blob/26.1.2/gpu-item-vertices/docs/flywheel-aic-postgres.md#三附件与半透明镜片)用 `-Parts` 扩展原始公开宿主，服务端将测试枪口、握把和固定瞄具装到带实例标记的枪上。工作台使用实际持枪的副本。近景、缩放和重开时，三个附件分别提交 48、72 和 96 个顶点。镜片为宿主独立的 `translucent_glass` 骨骼，24 顶点，Alpha 128。探针对照顶点中心间距，检查镜片和瞄具同心，并检查开启混合及各部件通过深度测试的样本。普通产物不带附件，仍保留测试镜片。

Iris 1.11.4、Sodium 0.9.2 和 Complementary Unbound r5.8.1 实测开启时保留授权，世界和工作台改画 264 顶点的原枪。画中画附件与玻璃继续绘制。关闭光影后，恢复 5,784 顶点的独立网格。当前未把受保护网格交给 Iris 的扩展顶点管线。未测高倍镜遮罩、动态准星或其他光影包。
