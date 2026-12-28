# 独立 tacz-model 类库构建记录

TaCZ 根工程把 `model` 注册为 `:tacz-model`，同时保留 `model/settings.gradle`，以便不解析游戏依赖就能单独编译。NeoForge 主源集直接编译同一份 Java 源码。渲染规则见[部件烘焙记录](portable-poly-mesh.md)。本次打包未添加 Minecraft 或 NeoForge API。

## 接口与来源

- Gradle 9.8.1 本机发行包，使用 `javap` 核对 `org.gradle.api.initialization.Settings#include(String...)`、`org.gradle.api.plugins.JavaPluginExtension#withSourcesJar()`、`setSourceCompatibility(JavaVersion)`、`setTargetCompatibility(JavaVersion)` 和 `org.gradle.api.publish.maven.MavenPublication#from(SoftwareComponent)`。发布沿用根项目的 `maven-publish` 插件，不配置远程仓库。
- 本仓库的 `PartModel#read(Reader)` 与 `PolyMeshData#writeTriangles(ByteBuffer,int)` 由[无窗口测试](../../model/src/smoke/java/com/tacz/guns/compat/meshloader/core/PartModelCheck.java)直接调用。测试输入为内联的单个三角形，检查定位节点过滤、枢轴、顶点坐标、UV、法线、三角形填充及大于 255 的部件编号。
- 开发探针在 `FW_PROBE_REGISTRY=true` 下由配套 Flywheel 的 `ServerSkinBindings` 启用 PostgreSQL 通道，检查 `FW_PG_HOST`。普通会话与本地演示端口仍各自独立。该探针不进入发行 JAR。

## 本机验证

使用 JDK 25 和本机 Gradle 9.8.1，仓库 Wrapper 仍为 9.2.1。命令入口见[开发指南](../DEVELOPMENT.md#桌面模型库)。

1. 独立执行 `-p model build publishToMavenLocal`，通过 `-Dmaven.repo.local` 指向隔离目录。生成 `dev.flywheel.aic:tacz-model:0.1.0-SNAPSHOT` 的 POM、Gradle 元数据、类库与源码包。外部 JVM 工程仅通过该坐标依赖模型库，编译并运行同一测试，输出 `TACZ_MODEL_PASS`。
2. 检查类库只含 `PartModel`、`PartModel.Part` 和 `PolyMeshData`，class 版本 65。两份 JAR 都保留 LICENSE 与 LICENSES.md。未打入游戏资源、Flywheel、Gson 或测试类。
3. 使用配套 Flywheel JAR、NeoForge 26.1.2.126、ModDevGradle 2.0.141 与离线可选依赖缓存，执行根工程 `build`，通过模组回归与 `:tacz-model:checkPartModel`。检查模组 JAR 中的模型类只有一份，探针及其 Mixin 配置均已排除。未复测默认 NeoForge 26.1.2.97、ModDevGradle 2.0.144、游戏内画面或数据库失联流程。
