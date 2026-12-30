# 26.1.2 方块枪身的世界绘制

## 结论与开关

保留 TaCZ 的资源解析、枪械逻辑、物品变换、动画、附件与材质选择。适用的原生方块枪身在第三人称和地面交给 Flywheel-AIC。两端独立安装 `flywheel_aic [1.0.7.4,1.1)`，同一份后端即可。玩家手部、GUI、工作台和 TML 多边形网格沿用各自的提交路线。

| 客户端参数 | 方块枪身 |
| --- | --- |
| `-Dtacz.aic.cubes=auto`（默认） | 高细节外部模型，首个有效可见布局达到 4,096 顶点才尝试加速 |
| `-Dtacz.aic.cubes=false` | 使用原 TaCZ 方块提交 |
| `-Dtacz.aic.cubes=true` | 允许低面数和 LOD 参与，用于对照 |

4,096 是本机观测到的 1,800 和 5,076 之间的保守选择，可能不适合所有驱动。四把低模在同一材质下原来只需要一次绘制，拆为四次增加开销。保留开关用于定位问题。开启光影包、非标准管线、非世界阶段和不支持的模型仍使用宿主提交。不能用该参数强行跳过材质、授权或后端检查。

## 接入点

- [GunRigBaker](../../src/main/java/com/tacz/guns/client/resource/GunRigBaker.java)只给原生外部方块模型和不含多边形的对应包装器配置计划。[BedrockModel](../../src/main/java/com/tacz/guns/client/model/bedrock/BedrockModel.java)按实际可见快照确定首次布局，姿态仍在提取阶段冻结。附件、激光和瞄具的功能任务各自提交。
- [BedrockWorldCubes](../../src/main/java/com/tacz/guns/client/renderer/snapshot/BedrockWorldCubes.java)按有序、可见、不可变的立方体列表共享局部坐标网格，姿态、贴图、光照和物品不进入网格键。每个提交刷新姿态并绑定当次纹理。缓存上限为 128 个布局和 64 MiB 顶点数据。每 60 帧清理超过 180 帧未使用的布局。换世界、资源重载和退出全部释放。上传失败时回退，已开始绘制的同次提交不再重放。
- 128 是当前每次绘制的姿态页容量。网格可分多页。超出一页时，首个未压缩快照走宿主。后续仅将满足条件的[匿名刚性叶节点](../../src/main/java/com/tacz/guns/client/model/bedrock/StaticGunCube.java)变换烘到父级网格，保持顺序和 UV。保留命名、功能、动态、独立发光和带子树节点。正常姿态、法线和部件光照每次传入。M4A1 未折叠时四把需要 20 次绘制，GPU 区间从 434 增至 973 微秒。折叠后四把各需一次绘制。
- [TaczDynamicItemModel](../../src/main/java/com/tacz/guns/client/renderer/item/TaczDynamicItemModel.java)在真实枪械掉落实体的 GROUND 提取中使用以 (0.5, 0.5, 0.5) 为中心的固定代理盒。原来模型的 `[0,1]` 经过物品变换后最低点为 −0.5，未含 bob 时就抬高 0.5625 格。实测两种立体枪身的新最低点为 −0.1875，抬升为 0.25 格。远景卡片使用对应的 3/8 半高。这个高度不随授权、换肤或附件改变，极端自定义模型仍可能与地面相交。

## 核对方法

按本机 26.1.2 未混淆源码和 NeoForge 26.1.2.126 的实际签名核对。

| 位置 | 使用的成员 |
| --- | --- |
| Minecraft 的世界提交 | `OrderedSubmitNodeCollector.submitCustomGeometry(PoseStack, RenderType, SubmitNodeCollector.CustomGeometryRenderer)`、`RenderType.pipeline()`、`VertexFormat.getVertexSize()` |
| 物品与掉落 | `ItemModelResolver.updateForNonLiving(ItemStackRenderState, ItemStack, ItemDisplayContext, Entity)`、`ItemStackRenderState.visitExtents(Consumer<Vector3fc>)`、`ItemStackRenderState.getModelBoundingBox()`、`ItemEntityRenderer.submit(ItemEntityRenderState, PoseStack, SubmitNodeCollector, CameraRenderState)` |
| NeoForge 事件 | `RenderFrameEvent.Pre`、`RenderLevelStageEvent.AfterOpaqueBlocks`、`RenderLevelStageEvent.AfterOpaqueFeatures`、`AddClientReloadListenersEvent` 继承的 `SortedReloadListenerEvent.addListener(Identifier, PreparableReloadListener)`、`GameShuttingDownEvent` |
| Flywheel-AIC | `ActorPose.pageCapacity()`、`ActorPose.set(int, Matrix4fc, Matrix3fc, int)` 和 [ActorRenderer](https://github.com/dalizi2333/Flywheel-AIC/tree/26.1.2/gpu-item-vertices/common/src/backend/java/dev/engine_room/flywheel/backend/actor) |

## 提交对照

下表在同一 854 × 480 离屏目标上比较同姿态、同贴图、同光照的已提取快照。左为 TaCZ，右为 Flywheel-AIC。时间列单位为微秒，每格为中位值 / P95。顶点数为整组。Glock 先近后远，M4A1 先远后近。

| 枪型 | 细节 | 数量 | 顶点 | CPU 提交 | GPU 区间 | 绘制 | 颜色平均绝对误差 |
| --- | --- | --- | ---: | --- | --- | --- | ---: |
| Glock 17 | 高 | ×1 | 5076 | 367.3 / 488.6 → 90.1 / 218.4 | 183.3 / 212.0 → 91.1 / 136.2 | 1 → 1 | 0.015 |
| Glock 17 | 高 | ×4 | 20304 | 712.4 / 915.5 → 246.6 / 460.3 | 603.1 / 812.0 → 356.4 / 452.6 | 1 → 4 | 0.017 |
| Glock 17 | LOD | ×1 | 480 | 93.2 / 150.4 → 65.6 / 157.0 | 71.7 / 87.0 → 71.7 / 110.6 | 1 → 1 | 0.006 |
| Glock 17 | LOD | ×4 | 1920 | 139.2 / 201.6 → 195.9 / 340.0 | 129.0 / 165.9 → 270.3 / 331.8 | 1 → 4 | 0.019 |
| M4A1 | 高 | ×1 | 10924 | 591.2 / 838.2 → 82.1 / 181.1 | 304.1 / 314.4 → 84.0 / 95.2 | 1 → 1 | 0.029 |
| M4A1 | 高 | ×4 | 43696 | 1716.2 / 2142.2 → 262.6 / 471.9 | 786.4 / 2971.6 → 271.4 / 483.3 | 1 → 4 | 0.032 |
| M4A1 | LOD | ×1 | 1800 | 153.8 / 215.5 → 77.8 / 166.6 | 90.1 / 98.3 → 67.6 / 170.0 | 1 → 1 | 0.016 |
| M4A1 | LOD | ×4 | 7200 | 344.7 / 462.8 → 267.2 / 519.4 | 238.6 / 293.9 → 283.6 / 406.5 | 1 → 4 | 0.019 |

- RTX 3060 Laptop，Minecraft 26.1.2、NeoForge 26.1.2.126、Java 25、`flywheel:indirect`，未启用光影。每项 32 对预热、120 对采样，逐帧交换先后顺序。主机计时覆盖写入和提交，包括 `endBatch`。GPU 计时取两次 GL 时间戳之差，延后 8 组读取，包含等待后续命令的间隙。绘制列中，宿主同材质共用一个缓冲并一次清空，按一次提交计算。后端按实际提交页计数，四个实例没有合成一个 draw。
- 每项抽 7 对图像。8 项共 56 对，alpha 差异为零，颜色误差按 0–255 标度统计，深度最大绝对差 0.000792，来自四把远景 Glock。高模最大深度差小于 0.000002。没有将读回开销计入计时。
- 基线每次写入 36 字节/顶点。四把高模 Glock 和 M4A1 每次分别写入 730,944 和 1,573,056 字节。Flywheel-AIC 每种高模常驻一份 182,736 和 393,264 字节的顶点缓冲。一个 128 部件姿态页预留 14,368 字节。高低模同时驻留的顶点缓冲分别为 200,016 和 458,064 字节，移除后回到零。这些数字不包含纹理、驱动内存、附件、深度缓冲或资源管理器。
- 测的是枪身已提取后的提交。没有把动画、快照生成、其他物体或整帧包含在内，不能据此换算游戏帧率。小规模对照仅取 1、4 两种数量。

### 分支验证

默认参数下另测带 TA31、RK-0 和枪口附件的 M4A1。女仆取得目标、命中，弹药 10 → 9。同款掉落物和持枪共享一份 418,032 字节的枪身网格。GPU 第三人称 251 次、地面 252 次，首个快照由宿主提交，移除后驻留零字节。关闭优化时两者均走宿主，枪身 GPU 提交为零。该数值不含各附件独立的几何。

用上游默认的 NeoForge 26.1.2.97 做干净编译时，JAR 生成成功，FML 启动单测时报告 Flywheel-AIC 需要 26.1.2.126。已把默认加载器版本对齐到 26.1.2.126。用仓库自带的 Gradle 9.2.1、ModDevGradle 2.0.144 和 JDK 25 直接执行 `gradlew.bat check jar`，15 项 JUnit 和配套检查通过。未切换模组版本字段。注册与资源 ID 保留上游值。

与上游 `1e75b26` 对照 API 包的 153 类、1,248 成员及全包可见的 1,417 类、10,129 成员均通过签名检查。该检查不保证外部模组直接注入私有方法或依赖具体渲染顺序时的兼容性。

### 复现

在 [Flywheel-AIC](https://github.com/dalizi2333/Flywheel-AIC/tree/26.1.2/gpu-item-vertices) 根目录运行，`$fw`、`$tacz` 指向独立构建的 JAR。[场景代码](../../verification/world-cubes)只参与临时客户端与专服验收。使用真实的高模和 LOD 分别计时。单独用 `getExternalModel(true)` 可能在 LOD 未就绪时得到高模。

```powershell
$run = './neoforge/src/verification/actors/run.ps1'
$src = '../TaCZ_Renovated/verification/world-cubes'
$prior = $env:JDK_JAVA_OPTIONS
try {
    foreach ($id in 'glock_17','m4a1') {
        $reverse = $id -eq 'm4a1'
        $env:JDK_JAVA_OPTIONS = "$prior -Dtacz.aic.cubes=true -Dcubes.model=tacz:$id -Dcubes.reverse=$reverse"
        & $run -Sources $src -Mods $fw,$tacz
    }
} finally {
    $env:JDK_JAVA_OPTIONS = $prior
}
```
