# 26.1.2 单件枪械的会话外观

## 选择规则

`ItemSkins.displayKey(stack)` 只读取物品状态。未安装配套 Flywheel 时，枪械返回内容 ID，其他物品返回 null。启用会话适配后，首先按 `tacz:display` 和当前枪械内容 ID 解析物品上由服务器写入的标记。标记不包含模型或授权。

| 标记与绑定 | 第一人称与物品栏行为 |
|---|---|
| 无匹配标记 | 查找原有内容 ID 的通用绑定 |
| 匹配标记，有当前连接的实例绑定 | 只使用该实例的材质、图标和受支持的网格 |
| 匹配标记，尚未授权或已经撤权 | 使用本地原外观，即使同款通用绑定仍有效 |

图集键始终保留原有物品及内容 ID。只有选中的绑定已安装时才追加对应的图标身份。未绑定的同款物品可复用同一张原始图标。原始 UUID、物品副本及配方信息不进入附加键。第一人称完整网格替换仍受[部件与材质条件](FLYWHEEL_HAND_26_1_2.md)限制。世界渲染和 PIP 不在本次接入范围内。

## 接口证据

- ① 本机 `minecraft-patched-26.1.2.126-sources.jar` 中的 `ItemStack#copy()` 保留组件副本。`TrackingItemStackRenderState#appendModelIdentityElement(Object)` 把附加元素写入 `getModelIdentity()` 所返回的列表。本次沿用 [TaczDynamicItemModel](../../src/main/java/com/tacz/guns/client/renderer/item/TaczDynamicItemModel.java) 已创建的 `RenderArgument.stack()`，图标键与后续图标绘制使用同一副本。
- 对照配套 Flywheel-AIC 的 `ItemSkinInstance` 源码和 `javap` 输出。服务端使用 `mark(ItemStack, Identifier, Identifier, UUID)` 和 `key(UUID)`。客户端通过 `target(ItemStack, Identifier, Identifier)` 取得精确目标或 null。在 [ItemSkins](../../src/main/java/com/tacz/guns/client/renderer/item/ItemSkins.java) 的可选桥接类初始化时链接该方法，旧版缺失接口时不注册会话接收器。
- 本仓库 `IGun#getGunId(ItemStack)` 取得内容 ID。`GunItemRendererWrapper` 经过 `ItemSkins.texture(ItemStack, Identifier, boolean)` 查询第一人称贴图和图标。`TaczPolyMeshGunModel` 经过 `ItemSkins.modelKey(ItemStack)` 把已安装的网格键传给 `PolyMeshGpuRenderer.submitBone(Matrix4f, Identifier, BakedBone, Identifier)`。各路径均通过同一函数解析物品目标，未新增游戏或加载器 API。

## 本地验证范围

- JDK 25、NeoForge 26.1.2.126、ModDevGradle 2.0.141、本地依赖缓存和配套 Flywheel JAR 下执行根工程 `build`。检查模组 JAR 提供 `displayKey(ItemStack)`，不含开发探针或配套模组类。
- 独立 JVM 加载模组 JAR 中的 `ItemSkins`，用最小化桩对象分别模拟未安装 Flywheel、缺少实例接口及支持实例接口。检查无可选依赖时回退、通用与专属贴图及图标同时存在、图集附加身份隔离、撤销专属后仍保留通用绑定。该检查不启动游戏，也不模拟 GPU 绘制。
- 实测本机 NeoForge 专服、PostgreSQL 和两个独立客户端。A 同时持两把 `fwprobe:gear`，只对标记的那把安装 Mare-io。交换热栏后，原槽的手持绘制由 5,784 顶点恢复为 264，选中另一槽后回到 5,784。两把枪的 GUI 图标提交与图集身份分别保持稳定，整个过程只上传一次替换网格。
- A 丢出标记枪后收到一次清除并释放资源。两端都收到同一掉落实体的物品数据，完整物品栈编码为 217 字节。B 拾取并选中它后使用 264 顶点宿主和原图标。专服确认按 B 的身份重新查到绑定且无授权，B 全程解码 0 份会话模型、0 次材质更新。测试只覆盖此样例的第一人称与 GUI。网络与储存检查见 [Flywheel-AIC 验收文档](https://github.com/dalizi2333/Flywheel-AIC/blob/26.1.2/gpu-item-vertices/docs/flywheel-aic-postgres.md)。
