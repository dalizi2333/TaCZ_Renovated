# 26.1.2 枪械工作台的会话材质预览

## 预览对象与回退

[工作台](../../src/main/java/com/tacz/guns/client/gui/GunSmithTableScreen.java)左侧旋转展示的是选中配方的产物。产物带单件标记时只查该件，未标记时按枪械内容 ID 查询。手持枪的单件授权不会转给同款配方。未安装配套 Flywheel 或未获授权时继续显示原枪。

工作台每帧创建 `GunPreviewRenderState.WorkbenchItem`。这个类型标记将预览与同样使用 `FIXED` 的世界物品展示框隔开。[动态物品模型](../../src/main/java/com/tacz/guns/client/renderer/item/TaczDynamicItemModel.java)仅在提取到纯材质绑定时向这一层传递[目标和安装身份](../../src/main/java/com/tacz/guns/client/renderer/item/WorkbenchMaterial.java)。不保存贴图句柄，也不创建新的预览缓存。

提交时[再次查找](../../src/main/java/com/tacz/guns/client/renderer/item/ItemSkins.java)当前绑定，目标按值比较，安装身份按引用比较。两者都匹配才使用基础色贴图。撤权、换绑、断线重连后，即使修订号或纹理名被复用，旧预览也只绘制原枪。下一帧重新提取。任一阶段出现独立网格时都保留原枪及其贴图，避免在宿主 UV 上套用另一套模型的材质。

此处仍由游戏的画中画渲染器绘制。未改动瞄准镜、物品栏图标、手部及世界绘制队列。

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

输出 `Workbench material checks passed`。覆盖物品副本、不同实例、单件与内容键隔离、撤权、安装令牌更换、纹理名复用、下一次提取和两阶段的独立网格回退。

本次测试只验证材质选择规则。尚未在游戏中验证工作台像素、换绑时序或物品展示框。实机复核时应保持配方选中，依次授权纯材质、换色、撤权和下发独立网格，同时对照同款物品展示框。
