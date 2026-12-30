# 开发指南

面向想构建、修改或贡献本仓库的开发者。玩家请看 [README](../README.md) 与
[COMPATIBILITY.md](COMPATIBILITY.md)。**AI 协作者先读根目录 [`AGENTS.md`](../AGENTS.md)**
（会话级强制规则），再读本文与 [`../CHARTER.md`](../CHARTER.md)。

## 环境与构建

- **JDK 25**（Minecraft 26.1.2 / NeoForge 官方要求）
- Gradle Wrapper 9.2.1（仓库自带，勿升级）
- 默认 NeoForge 为 `26.1.2.126`，与 Flywheel-AIC 的最低版本一致。上游 `26.1.2.97` 无法在测试时加载该后端。
- 当前需要 `flywheel_aic` 版本 `[1.0.7.4,1.1)`，请按扩展 ID 核对版本。只看兼容 Flywheel 的文件名不足以区分构建。[方块枪身 A/B](records/FLYWHEEL_WORLD_CUBES_26_1_2.md)和[逐枪外观的测试步骤](records/FLYWHEEL_WARDROBE_26_1_2.md)包含本地和双客户端验证。
- 编译需要包含 `dev.engine_room.flywheel.backend.item.RigidPartMesh`、`dev.engine_room.flywheel.api.skin.ItemSkinInstance`、`PackIndex`、`RenderAssets` 与 `ServerAssetPacks` 的配套 Flywheel-AIC JAR
  （`compileOnly`、`localRuntime` 和 `testRuntimeOnly`，需要 `ArmSubmission`）。禁止内嵌、复制类或打包后端。先在配套仓库执行 `./gradlew :flywheel-neoforge:jar`。
  本仓库默认读取 `../Flywheel-gpu-item-vertices/neoforge/build/libs/flywheel-neoforge-1.0.7-mc26.1.jar`，
  也可给下列命令追加 `-PflywheelJar=/path/to/flywheel-neoforge-1.0.7-mc26.1.jar`。
- **不要配置 mappings / parchment / Yarn**——26.1+ 游戏本体未混淆，直接读源码。

```bash
./gradlew build        # 产物在 build/libs/
./gradlew runClient    # 自动加载独立的 Flywheel-AIC
./gradlew runServer    # 专用服务端（无 GUI 环境的冒烟手段）
```

[本机几何缓存与服务器外观输入](records/FLYWHEEL_ASSETS_26_1_2.md)说明可缓存的来源、预热、运行时保留的数据和撤权边界。使用 `runProbe` 可同时检查新旧 Bedrock 模型的镜像、逐面 UV 和错误处理。配套服务端通过当前启用的数据包发现外观。服务端模组无需安装 Iris、Sodium 或 Colorwheel。

默认跳过 Minecraft 源码重编译。需要挂载反编译源码时加 `-PwithMinecraftSources`。

### 桌面模型库

单独构建只需 JDK 21 及以上。TaCZ 根工程的 `build` 也包含 `:tacz-model:build`，模组继续编译同一份模型源码。桌面使用时可直接从仓库根目录运行下面两条命令，跳过 NeoForge 及配套 Flywheel JAR。

```bash
./gradlew -p model build
./gradlew -p model publishToMavenLocal
```

类库和源码包在 `model/build/libs/`。第二条命令将这两份 JAR 和依赖信息写入本机 Maven 仓库。其他 Gradle 项目可声明以下依赖。

```groovy
repositories {
    mavenLocal()
    mavenCentral()
}
dependencies {
    implementation 'dev.flywheel.aic:tacz-model:0.1.0-SNAPSHOT'
}
```

通过 `com.tacz.guns.compat.meshloader.core.PartModel.read(Reader)` 读取单个几何文件，遍历 `parts()` 获得部件枢轴和网格。用 `part.mesh().writeTriangles(buffer, slot)` 将三角形写入本机字节序缓冲区。每个四边形需要 6 × 36 字节，顶点顺序与[部件烘焙说明](records/portable-poly-mesh.md)一致。宿主负责纹理、姿态、动画和绘制。参考[独立调用测试](../model/src/smoke/java/com/tacz/guns/compat/meshloader/core/PartModelCheck.java)及[打包和验证记录](records/MODEL_LIBRARY_26_1_2.md)。

### 第一人称 TML 合批与资源加载

为同型号枪分配不同外观时，服务端在发放单件、不可堆叠的枪之前调用 `ItemSkinInstance.mark(stack, adapter, content, instance)`。适配器用 `tacz:display`，内容 ID 取 `IGun#getGunId(stack)`，每件使用独立 UUID。下发材质、模型和撤权时，均用 `ItemSkinInstance.key(instance)` 作为目标。授权由服务端校验，物品标记只标识目标。未标记枪仍按内容 ID 查询。客户端可用 `ItemSkins.displayKey(stack)` 查询当前目标，详见[接口与验收边界](records/FLYWHEEL_ITEM_INSTANCE_26_1_2.md)。

地面与第三人称主手使用与第一人称相同的目标。服务端应按观察者决定保留或撤销绑定。换手或拾取物品只会同步标记，不会向新持有人授予皮肤。专服联测观察点见[世界渲染记录](records/FLYWHEEL_WORLD_26_1_2.md)。

工作台的旋转预览每帧从配方产物提取外观。只有 `GunPreviewRenderState.WorkbenchItem` 下的 `FIXED` 层读取预览绑定，物品展示框仍走原路径。提交时重新核对目标、安装身份和绑定类型。纯材质替换基础色，兼容的独立网格直接绘制到当前画中画目标。未获授权或匹配失败时保留宿主几何和贴图。回归命令及边界见[预览记录](records/FLYWHEEL_PREVIEW_26_1_2.md)。

`DisplayModel.prepare` 与 `prepareWorld` 返回借用的网格。相同 `SkinAsset` 对象和相同宿主批次复用一份网格，调用方不得主动关闭。每次绘制应重新查询目标绑定，已撤销的 `DisplayModel` 不再接受网格请求。宿主结束最后一次提交后调用 `ItemSkins.releaseBatch(batch)`。缓存的范围、128 MiB 顶点预算与回退规则见[网格共享记录](records/FLYWHEEL_SHARED_MESH_26_1_2.md)。

开发运行环境默认加载配套 JAR。可用 JVM 参数
`-Dtacz.flywheel.enabled=false` 单独关闭合批。按[手部验收记录](records/FLYWHEEL_HAND_26_1_2.md)
运行 `./gradlew runProbe -PprobeBackend=tml -PprobeEnabled=false` 和 `./gradlew runProbe`，对照测试模型 `fwprobe:gear`
在资源重载前后的绘制与上传次数。判据见[探针记录](records/FLYWHEEL_PROBE_26_1_2.md)。

加 `-PprobeSkins=true` 可验证服务端下发基础色与物品栏图标。可选的
`-PprobeYsmJar=<配套 YSM 开发 JAR 路径>` 会同时验证 YSM 会话版本。图集计数仅用于开发客户端。
在会话测试中传入 `-PskinPort=<本机端口> -PskinDigest=<小写 SHA-256>` 可独立验证 FWS1 模型替换。
加 `-PskinAuto=true` 验证配套 Flywheel 的进服下发。模型测试和 YSM 联测分开运行。
验证共享资产库时，使用配套 Flywheel 的 `-PwithPostgres` 构建，在测试内置服进程按 Flywheel 的 `docs/flywheel-aic-postgres.md` 提供数据库环境变量（含 `FW_PG_HOST`），设置 `FW_ADAPTER=tacz:display`、`FW_TARGET=fwprobe:gear`、`FW_PROBE_REGISTRY=true`。此模式不传 `-PskinPort`，不再依赖独立 HTTP 服务。断库、恢复和撤权时的观察点见[旧版探针记录](records/FLYWHEEL_REGISTRY_26_1_2.md)，其中旧服务部署方式已停用。
发布 JAR 会排除测试类、探针 Mixin 和对应的元数据条目。

复测 [Iris 独立网格](records/FLYWHEEL_IRIS_26_1_2.md)需要提供 `FlwLibLink#drawOutsideIris(Runnable)` 的配套 Flywheel。
在 Flywheel 的联机脚本中分别使用 `-Parts -Instances -Observers` 和 `-Parts -Combined -Workbench`，两轮都加
`-IrisFixture <测试目录>`。该目录的 `mods` 放 Iris 和 Sodium，`shaderpacks` 放一份兼容的光影包。仅 A 安装光影。
前一条命令还会复测[丢枪与拾取](records/FLYWHEEL_PICKUP_26_1_2.md)。查看两端的 `IRIS_MOVE_PASS` 和 `IRIS_TRANSFER`，区分原枪回退、空白帧、拾取动画和手持重叠。

在第一组参数中加入 `-Refit -Optics` 可复测[改装菜单、物品栏闪光和四倍镜](records/FLYWHEEL_S3_26_1_2.md)。需要可交互的双窗口，A 需要捕获鼠标。使用 Flywheel-AIC 的 `make-mare.mjs <输出.fwskin> --pbr` 制作 FWS2，配套适配器会在登录时声明能力。光影包启用 LabPBR 后加 `-RequirePbrSamplers` 核对实际程序绑定。省略 `-IrisFixture` 和 `-RequirePbrSamplers` 可复测普通合批与目镜裁剪。

服务端首次加载和数据包重载时，`CommonAssetsManager` 在 `DefaultDataComponentsBoundEvent`
的 `SERVER_DATA_LOAD` 分支初始化配方结果。客户端 F3 + T 仅重载资源包，无法覆盖
[组件绑定时序](records/COMPONENT_BINDING_26_1_2.md)。

### 玩家动作联调

[动作测试](records/FLYWHEEL_ACTIONS_26_1_2.md)由 Flywheel-AIC 独立验证工程运行。可选 PAL 只需放入测试客户端。测试 Better Combat 时按其双端依赖安装。普通构建不包含测试探针和可选模组。

### Lua 脚本环境回归

有 Python 3 与 JDK 25 时，可不启动 Minecraft、不下载 Gradle 依赖执行：

```bash
python3 scripts/test_script_globals.py
```

脚本从 `ScriptManager` 提取实际 `secureStandardGlobals()` 与 LuaJ imports，用仓库
内置 jar 编译并执行字符串 API、`require/preload`、未加载库和环境重建回归，同时编译
内置 Lua 脚本（不执行其游戏逻辑）。工具默认取 `JAVA_HOME` 或 `PATH`，也可用
`--java` / `--javac` 指定可执行文件。失败返回非零；**不能替代 `./gradlew build`
或客户端/专用服务端实机验收**。

### 发布门禁回归

```bash
python3 -m unittest discover -s scripts/tests -p 'test_release_*.py' -v
```

只需 Python 3.11+，用临时合成 ZIP 验证版本/tag/正文、mods.toml、mixin、AT 与 JarJar
的拒绝路径，不需要下载游戏依赖。最终 jar 的 L0 检查用
`python3 scripts/verify_release.py --tag <tag> --artifact`；部署与正文准备见
[`publish/ci/README.md`](publish/ci/README.md)。正文仍为 `UNRELEASED` 或版本头不匹配时会被
预检主动拦截；R3-hotfix2 已同步为当前版本头，不需要也不应删除门禁。

## 版本号（红线）

`mod_version` 必须是 `1.1.8+neoforge...`（SemVer **build metadata**）。
**禁止** `1.1.8-neoforge...`：`-` 是 pre-release，排序在 1.1.8 之前，
枪包的 `>=1.1.8` 检查会静默失败。

## 项目规则

| 文档 | 内容 |
|---|---|
| [`../CHARTER.md`](../CHARTER.md) | 工作合同：版本决策、参考仓库边界、事实来源层级、**洁净室条款** |
| [`records/`](records/) | 各工作包的 API 证据与冒烟记录（冻结快照，见下） |
| [`../LICENSES.md`](../LICENSES.md) | 依赖与许可证清单、Jar-in-Jar 说明 |
| [`../CHANGELOG.md`](../CHANGELOG.md) | 版本历史 |

三条最重要的：

1. **洁净室**：禁止以任何形式接触 CurseForge `tacz-port`（guilhermez1989）的 jar。
2. **API 必须有证据**：任何非平凡 API 调用要能指认 `类#方法(签名)` + 来源
   （层级见宪章第 3 节），并记入对应的 records 文档。
3. **参考边界**：游戏语义抄 Fabric 26.1.2 分支，加载器习语抄 MUKSC 1.21.1，
   **MUKSC 的渲染代码一行不抄**（宪章第 2 节的表格是完整版）。

## 进度与记录约定

- **进度不进 README。** 历史看 git log 与 `CHANGELOG.md`；发版时更新 changelog。
- **改 `mod_version` 必须同步 README 与 CHANGELOG**，自检：
  `bash scripts/check_release_consistency.sh`（发布/合并前加 `--strict`）。
  检查点清单见 [`../AGENTS.md`](../AGENTS.md) §1。
- `docs/records/` 是**冻结审计快照**（API 证据、冒烟日志、决策与踩坑记录），
  完成后不回头改写；其中的交叉引用可能指向当时的旧文件名。
- 面向人的活文档只有：README、CHANGELOG、`docs/COMPATIBILITY.md`、本文件。
  改动影响到玩家可见行为时同步更新前三者。

## 谱系

双亲结构：语义主线来自姊妹项目（Fabric），加载器习语参考 MUKSC（辅，26.2 起退场）。

```
MCModderAnchor/TACZ  (1.20.1 Forge, 官方源头)
        │
        └── Sh1roCu/TACZ-Refabricated  (1.21.1 Fabric)
                  │
                  └── q14433686-arch/TaCZ_Refabricated_Unofficial
                      (Fabric 26.2 / 26.1.2 / 1.21.11 —— 姊妹项目)
                            │
                            │  游戏语义（主）
                            ▼
                ┌─────────────────────────────────┐
                │  本仓库  TaCZ: Renovated         │
                │  (NeoForge 26.1.2，modId=tacz)  │
                └─────────────────────────────────┘
                            ▲
                            │  加载器习语参考（辅；渲染代码零采用）
                  MUKSC/TACZ-1.21.1  (NeoForge 1.21.1)
```

全谱系 GPL-3.0：衍生合法，义务是发布二进制必须同步提供完整对应源码并保留版权声明。
项目显示名 **TaCZ: Renovated** 只是品牌；modId、包名、版本号串不随名字变
（命名决策：[`records/NAMING_DECISION.md`](records/NAMING_DECISION.md)）。
