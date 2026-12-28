# NeoForge 26.1.2 默认组件绑定与资源初始化顺序

## 现象及范围

在基线 `400b986` 的开发客户端加载全新世界时，使用原有 TML 和启用 Flywheel 的两次试跑各记录了 172 次 `Components not bound yet`。两组异常都出现在服务端数据加载阶段，早于探针提交第一帧测试模型。齿轮测试资源未提供配方。

受影响的是 `RecipeManager` 中由 `GunSmithTableSerializer` 构造的对象。`GunSmithTableResult#init()` 捕获运行时异常后缓存空结果，且在 `finally` 中设置 `initialized = true`。同一对象再次初始化时不会重试。`TimelessAPI#getRecipe(Identifier)`、`getAllRecipes()` 和菜单也会从独立的 `TableRecipe` 数据构造对象。上述日志无法证明所有界面均缺少这些结果。

## 调用顺序及证据

以下行号来自本机 `minecraft-patched-26.1.2.126-sources.jar` 与 `neoforge-26.1.2.126-sources.jar`。

| 位置 | 核对结果 |
| --- | --- |
| `WorldLoader.java:80`、`MinecraftServer.java:1587` | 初次世界加载和服务端数据包重载都会调用 `ReloadableServerResources#updateComponentsAndStaticRegistryTags()`。 |
| `ReloadableServerResources.java:172–176` | 先应用注册表标签，派发 `TagsUpdatedEvent.ServerDataLoad`，再执行 `DataComponentInitializers.PendingComponents#apply()`，最后派发 `DefaultDataComponentsBoundEvent(false, false)`。调整标签事件的优先级仍会早于组件绑定。 |
| `ItemStack.java:244–254`、`Holder.java:272–274` | `ItemStack(ItemLike, int)` 委托到 `ItemStack(Holder<Item>, int)`。后者访问 `Holder.Reference#components()`，组件为空时抛出上述异常。 |
| `net.neoforged.neoforge.event.DefaultDataComponentsBoundEvent:12–54` | `getUpdateCause()` 返回 `UpdateCause`。新监听器只处理 `SERVER_DATA_LOAD`，跳过客户端数据包触发的事件。集成服务器首次加载可以在客户端线程执行，故按事件来源判断。 |

## 改动与复测

[CommonAssetsManager](../../src/main/java/com/tacz/guns/resource/CommonAssetsManager.java) 将现有解析循环移到组件绑定完成的事件。原有配方筛选、空值检查、错误处理、资源同步和渲染路径保持不变。

复测时应使用新启动的客户端分别验证原有后端与 Flywheel，确认首次世界加载仍打印资源统计，且没有上述异常。服务端数据包重载与客户端资源包重载分属两条路径，单独执行 F3 + T 无法覆盖前者。
