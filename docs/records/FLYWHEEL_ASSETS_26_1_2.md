# 26.1.2 本机几何缓存和按需上传

## 资产边界

[ClientAssetsManager](../../src/main/java/com/tacz/guns/client/resource/ClientAssetsManager.java) 只在安装配套 Flywheel-AIC 时使用 [IndexedBedrockManager](../../src/main/java/com/tacz/guns/resource/manager/IndexedBedrockManager.java)。按优先级处理覆盖后有效的 `geo_models`，仅持久化来源为内置或默认的资源。其余走原加载器。解析器标识包括首选模型法线、反向绕序和翻转法线三个选项。解析器语义变化需修改标识，二进制布局变化需修改产物版本。冷启动通过本仓库 Gson 适配器和 poly_mesh 解析器生成产物，热启动直接解码。应用阶段才切换整份映射。

[ModelBinary](../../src/main/java/com/tacz/guns/client/resource/pojo/model/ModelBinary.java) 只读写明确列出的字段。保留空值、旧版几何、新版几何列表、逐面 UV 和显式镜像标志。宿主的 `deco()` 可修改立方体，故每次获取时从紧凑字段生成独立对象。共享库保留只读的网格列，供后备绘制和改变光照后的重新烘焙使用。编码产物预算按唯一内容计 96 MiB，超出后使用原加载器。这个数字不含解码后的堆、纹理和 GPU 缓冲。

[FlywheelParts](https://github.com/dalizi2333/TaCZ_Renovated/blob/3d71f297d199af2358b504a72341e6060c23622d/src/main/java/com/tacz/guns/compat/meshloader/render/FlywheelParts.java) 用有序的来源标记及烘焙光照作为本地布局键。相同布局的顶点上传可复用，每次渲染仍从当前骨骼取矩阵。最后一个引用关闭时释放缓冲。会话替换由 [ItemSkins](../../src/main/java/com/tacz/guns/client/renderer/item/ItemSkins.java) 单独持有，常规网格和 Iris 布局共用 128 MiB 替换顶点预算。受保护的远端数据不进本机索引。仅用于编译的闭包不进入常驻 GPU 键。射击、挂点、配方、动画和常规纹理继续由本模组管理。桌面模型库没有数据库依赖。

## 服主输入

[ServerSkinCompiler](../../src/main/java/com/tacz/guns/compat/meshloader/core/ServerSkinCompiler.java) 在服务端安装配套模组时注册。数据包用 `data/<命名空间>/flywheel/tacz/<外观名>/skin.json`。必填 `version` 为 1，`model` 指向单个 Bedrock 几何的 poly_mesh 文件，`palette` 为 16×16 PNG，`icon` 为 32×32 PNG。可选 `normal` 和 `specular` 必须成对且与调色板同尺寸。清单和各依赖使用当前外观目录的相对路径。限制为 1 至 32 个部件和最多 4096 个面。编译结果是受限的 FWS1 或 FWS2 显示数据，不能执行枪包脚本。配套 Flywheel-AIC 的 `Manage.java catalog` 可查询已编译的 ID 和摘要。只有服主的明确操作能创建授权或绑定。

## 接口证据

- ① Minecraft 26.1.2 的 NeoForge 26.1.2.126 patched sources。覆盖后资源通过 `ResourceProvider#getResource(Identifier): Optional<Resource>` 取得，`ResourceManager` 继承该接口。`Resource#source(): PackResources`、`PackResources#location(): PackLocationInfo`、`PackLocationInfo#source(): PackSource` 提供来源。只接受 `PackSource.DEFAULT` 和 `PackSource.BUILT_IN`，不接受 `PackSource.SERVER`。指纹和编译分别调用 `Resource#open(): InputStream`、`Resource#openAsReader(): BufferedReader`。准备入口沿用 `SimplePreparableReloadListener<T>#prepare(ResourceManager, ProfilerFiller): T`。
- 加载器接口直接核对配套 NeoForge 使用的 FML 11.0.15 构件，使用 `javap` 检查 `ModList.get(): ModList`、`ModList#isLoaded(String): boolean` 和 `FMLPaths.GAMEDIR.get(): Path`。这些是加载器 API。
- ③ 本仓库的 [LazyJsonDataManager](../../src/main/java/com/tacz/guns/resource/manager/LazyJsonDataManager.java) 负责旧路径，未安装配套库时不触发新类加载。外部实验 API 直接核对 [Flywheel-AIC 26.1.2 配套提交](https://github.com/dalizi2333/Flywheel-AIC/commit/f89e8cdf60c999cb57d83f28bc727f9aa0ec307e) 的 `api.database.PackIndex#prepare(Collection<PackSource>, long, Decoder<T>): Library<T>`、`api.asset.RenderAssets#acquire(K, long, Supplier<G>): Instance<Void>` 和 `api.asset.ServerAssetPacks.register(String, String, String, boolean, Compiler): void`。引用的基准版本均需同时包含这三个入口，同版本号的早期构建不够。

## 实机与对照

- Windows x64、JDK 25、NeoForge 26.1.2.126，离线构建使用本机可用的 ModDevGradle 2.0.141 依赖覆盖。保留仓库声明的版本，结果不代表已重新解析其默认依赖。运行 [开发指南](../DEVELOPMENT.md) 的单枪探针，包含 264 顶点的 `fwprobe:gear`。冷启动编译 265 个资源，编码总量 8,574,570 字节。新进程和资源重载均为 265 命中，单独修改一个模型后 264 命中、1 编译。重载前后各 60 帧，每帧 1 次绘制，两个阶段各预热上传 1 次，稳定阶段不再上传顶点。移除 Flywheel 后使用 TML，同样通过重载前后各 60 帧，每帧 3 次绘制，稳定阶段无顶点上传。
- [GeometryProductProbe](../../src/probe/java/com/tacz/guns/probe/GeometryProductProbe.java) 使用实际 Gson 入口比较字段、编码往返、镜像继承、显式关闭镜像、逐面 UV、二次解码隔离及损坏输入拒绝。探针仅用于开发环境。
- 服务器使用明文马娘枪与本地测试角色各一份。全新库两项均编译，重启热命中 2 项，改一份依赖后仅重编 1 项，移除及恢复一份输入后索引相应减少及增加 1 项。只给观察者 A 授权，观察者 B 的模型数和字节数均为 0。两端的本机资产库和编译索引摘要未变。
