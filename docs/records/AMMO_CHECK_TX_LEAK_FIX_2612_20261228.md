# 弹药检查泄漏根事务 / 误扣散弹修复记录（26.1.2 线，2026-12-28）

> 性质：**对齐姊妹分支官方热修的明确根因缺陷修复（非新造实现）**。外部报告：NeoForge `26.1.2` +
> `tacz-1.2.0-neoforge.26.1.2.R1.jar`，检查弹药后在 `Server thread` 与 `Render thread` 上，
> 其它 mod（如 Powah）随后开启根事务时抛 `IllegalStateException: A root transaction ... is already active on this thread`。
>
> 修复落点：`src/main/java/com/tacz/guns/api/item/ammo/AmmoSourceRegistry.java` 的
> `hasAmmo(ResourceHandler<ItemResource>, Player, ItemStack)` 散弹试抽段。**本文件修复后与 `origin/26.2`
> 逐字节一致**（工作区与 `origin/26.2` 的 `git hash-object` 均为 `84aee7228bed12f4bb90d8e70d83a474da351817`，
> `git diff origin/26.2 -- <该文件>` 为空）。
>
> 验证口径：已在 **NeoForge ModDevGradle `unitTest` 真实运行时**中实测——原版代码 6 个用例全失败
> （误扣弹药 + 同线程 `IllegalStateException`），最终对齐代码 `clean test build check` `BUILD SUCCESSFUL`
> （`AmmoSourceRegistryTest` 6/6 + `ScriptManagerTest` 5/5，`check` 全部回归门禁通过，`build` 产出正常 jar）。
> 本地使用用户提供的 Gradle `9.9.4` 发行版（wrapper 的 `9.2.1` 下载超时，`gradle-wrapper.properties` 未改）
> + 仓库外临时 init 脚本做镜像重定向完成构建（未改 `build.gradle` / `settings.gradle` / `gradle.properties`）。
> **游戏内与 Powah 同包未在本机实测**（但同代码已在 `26.2` R1-hotfix 官方记录中做过散弹生存换弹与专服实机复测，见 §1 溯源）。

## 1. 跨分支溯源（为什么是「漏移植热修」而不是新问题）

用 `git log` / `git blame` / `git tag --contains` / `git show` 逐分支核实：

1. **引入**：`bc551c4614869acdb817cca8cb80ec45c43d4ee3`（`2026-12-20 18:10:09 +0800`，`feat(26.1.2): port 1.2.0 feature set from sister line (#81)`）把
   `hasAmmo` 从旧 `IItemHandler.extractItem(i, ..., true)` 迁到 `ResourceHandler.extract(..., Transaction)` 时写入：
   `int extractable = itemHandler.extract(i, itemHandler.getResource(i), 1, Transaction.openRoot());`。
   旧 `hasAmmo` 从未用过 `Transaction`（此前用 `simulate=true`），不是今天（12-28）引入。
2. **26.2 在次日就修过同一个 bug**：`26.2` 同样在初版带这个裸 `openRoot()`，并于 **`2c9f97746cb2b63d192f105babd6269f6d197cfb`**
   （`2026-12-21 00:52:05 +0800`，`fix(26.2): close loose-ammo probe transaction and release R1-hotfix [skip ci]`）修复。
   - 该提交针对的 `AmmoSourceRegistry.java` **父 blob 是 `35cd1ddb`**（`git show 2c9f9774` 中 `index 35cd1ddb..84aee722`），
     与 `26.1.2` 修复前的文件 blob **完全相同**（`git diff` 前文件 hash 亦为 `35cd1ddb`）。
   - 官方记录 `docs/records/AMMO_QUERY_TRANSACTION_HOTFIX_262_20261221.md`（`origin/26.2` 上）写明：
     该 bug 是 **2026-12-21 对 26.1.2 线的并行运行时审计发现**，并明确记录「26.1.2、1.21.11 的目标源码也含同一行实现，
     将在各自版本按同样方式修复和验证」；26.2 侧据此撤回 `26.2` R1 并发布 `26.2` R1-hotfix（含生存模式 M870 + 64 发散装弹换弹、
     专服启停与联机实机复测日志与截图证据）。
3. **26.1.2 把那次热修漏掉了**：
   - `26.1.2` 上 `AmmoSourceRegistry.java` 的提交历史只有 `bc551c46`（12-20）与初始提交 `43f21443` —— `2c9f9774` 从未回合到 `26.1.2`。
   - `git tag --contains bc551c46` 包含 `26.1.2的mod文件_1.2.0_R1` **和** `26.1.2的mod文件_1.2.0_R1-hotfix`。
     **注意命名陷阱**：两个分支都有叫「R1-hotfix」的 tag，但 `26.2` 的 R1-hotfix 修的是本事务 bug，而 `26.1.2` 的 R1-hotfix
     修的是另一批问题（CHANGELOG 中 PR #91/#92 等），**并没有修掉这个事务泄漏**。
   - 分支横向对照 `hasAmmo`：
     - `origin/26.2`（`2c9f9774` 后）、`origin/26.3`、`origin/26.4`、`origin/26.4.1`：均无内联裸 `openRoot()`，用 try-with-resources 关闭回滚；
     - `origin/1.21.11`：仍是旧 `IItemHandler` 体系（无 NeoForge `ResourceHandler` `Transaction`），无此问题；
     - 仅 `origin/26.1.2` 带此回归。

## 2. 根因机理（NeoForge `26.1.2.97` 官方源码与字节码核实）

`Transaction.openRoot()` 返回值内联传给 `extract`，不存变量、不 `commit()`、不 `close()`，产生三重后果：

1. **线程局部事务栈永久泄漏根事务**：`TransactionManager` 用 `ThreadLocal<TransactionManager> MANAGERS` 按线程维护
   `stack` 与 `currentDepth`（`TransactionManager.java:20,23-24`），只有 `close()` 才执行 `currentDepth--`
   （`Transaction.java:154-159,230-231`）。不关闭则 `currentDepth` 永停 `0`、`open` 永为 `true`；之后同线程任何
   `openRoot()` / `open(null)` 都命中 `TransactionManager.java:41-44` 抛
   `IllegalStateException: A root transaction of \`<最早泄漏的调用类>\` is already active on this thread <线程> when \`<后来者类>\` tried to open.`
   —— Powah 在栈顶只是「后来者」，真正埋雷的是先执行 `hasAmmo` 的 TACZ；TACZ 自己后续 `hasAmmo` 或 `consumeAmmo` 的 `openRoot()` 也会同样抛。
2. **查询变真扣弹**：`StacksResourceHandler#extract`（`StacksResourceHandler.java:258-276`）先 `updateSnapshots` 再立即
   `stacks.set` 改库存，只有中止时 `SnapshotJournal#onClose` 才 `revertToSnapshot` 回滚（`SnapshotJournal.java:131-140`）。
   永不关闭 ⇒ 每次查到散弹真扣 1 发、快照与 journal 引用滞留、`onRootCommit`（`setChanged`）不触发。
3. **双线程各自中招**：Render 线程经 `GunAnimationStateContext#hasAmmoToConsumeInEntity`（`GunAnimationStateContext.java:215`）、
   `LocalPlayerReload` → `canReload`（`LocalPlayerReload.java:90`）；Server 线程经 `LivingEntityReload` →
   `gunItem.canReload`（`LivingEntityReload.java:70` → `AbstractGunItem.java:161`）等进入同一 `hasAmmo`，污染各自 `ThreadLocal` 栈。

## 3. API 证据（宪章 §3，官方 `neoforge-26.1.2.97-sources.jar` + universal jar / patched MC jar `javap` 核对）

`Transaction` 系列在 `neoforge-26.1.2.85` 与 `26.1.2.97` 源码逐行无差异，`javap` 签名一致：

| 类#方法(签名) | 关键行号与签名语义 | 证据位置 |
|---|---|---|
| `Transaction#openRoot()` | `public static Transaction openRoot()`（`Transaction.java:73-76`）委托 `manager.open(null, callerClass)`；当前线程已有事务时抛 ISE（javadoc 71 行、`TransactionManager.java:36-44`）。 | `Transaction.java`、`TransactionManager.java`（26.1.2.97 sources） |
| `Transaction#open(@Nullable TransactionContext parent)` | `public static Transaction open(@Nullable TransactionContext parent)`（`Transaction.java:94-97`）；`parent == null` 等价 `openRoot()`；非 null 时须为当前打开事务，创建嵌套子事务（类 javadoc 26-30 行、方法 javadoc 88-92 行）。 | `Transaction.java`、`TransactionManager.java:37-40` |
| `Transaction#getCurrentOpenedTransaction()` | `public static TransactionContext getCurrentOpenedTransaction()`（`Transaction.java:125-135`，`@Deprecated` + `@Nullable`）。javadoc（113-120 行）指定用途：「方法在事务链中但当前事务未作为参数传入且无法改变方法签名」。`currentDepth == -1`（含 `ROOT_CLOSING`）返回 `null`；栈顶 `open` 时返回当前 `Transaction`；`CLOSING` 中抛 ISE。 | `Transaction.java:113-135` |
| `Transaction#close()` / `commit()` | `commit()`（146-148）走 `close(false)` 提交；`close()`（154-159）在未关闭时走 `close(true)` **中止回滚**。类 javadoc（23-25 行）确认不调 `commit` 直接关闭即取消修改。try-with-resources 在 `return` 与异常路径都保证 `close()`。 | `Transaction.java:137-159,205-236` |
| `SnapshotJournal#onClose` / `StacksResourceHandler` | `SnapshotJournal.java:131-140`：中止时 `revertToSnapshot` + `releaseSnapshot`，**不入队** `rootCommitQueue`（不触发 `onContentsChanged`）。`StacksResourceHandler.java:290-293`：直接恢复快照栈。 | `SnapshotJournal.java`、`StacksResourceHandler.java` |
| 先例：`ItemUtil#insertItemReturnRemaining(...)` 与本分支姊妹实现 | `ItemUtil.java:74-90`：`try (var tx = Transaction.open(transaction)) { ... if (!simulate) tx.commit(); }`（69-71 行 javadoc：嵌套事务回滚，传 `null` 开根）。`26.2` 官方热修 `2c9f9774` 与本修复用同一 `Transaction.open(Transaction.getCurrentOpenedTransaction())` 结构且恒不 `commit()`。 | `ItemUtil.java:62-90`、`git show 2c9f9774` |

测试代码中额外使用的 NeoForge/26.1.2 方法（均已在 `minecraft-patched-26.1.2.97.jar` 上 `javap` 核实并在真实 unitTest 跑通）：
- `MappedRegistry#unfreeze(boolean)`（`public void`）：传 `false` 仅清 `frozen` 标志、保留 `allTags` 绑定；配 `MappedRegistry#freeze()`（`public Registry<T>`）恢复冻结。用于在 NeoForge unitTest 已冻结的 `BuiltInRegistries.ITEM` 中临时注册测试物品（不 unfreeze 直接 `new Item` 会抛 `Registry is already frozen`，实测遇到并已改正）。
- `Holder$Reference#bindComponents(DataComponentMap)`（`public void`）与 `DataComponentMap#builder()` / `DataComponentMap$Builder#set(DataComponentType, T)` / `build()`：晚注册物品的 Holder 默认组件不经 bootstrap 自动绑定（不绑会抛 `Components not bound yet`，实测遇到并已改正），注册并重新冻结后显式绑定含 `MAX_STACK_SIZE=64` 的最小组件表。

## 4. 改动内容

- `src/main/java/com/tacz/guns/api/item/ammo/AmmoSourceRegistry.java`
  - **原样采用 `26.2` 官方热修提交 `2c9f9774` 对该文件的改动**（其基底 blob `35cd1ddb` 与 `26.1.2` 当前文件相同，补丁无偏移精确应用）：
    - 方法上加 `@SuppressWarnings("deprecation") // We have no transaction parameter; NeoForge explicitly permits this bridge.`；
    - 散弹试抽改为：
      ```java
      int extractable;
      try (Transaction probe = Transaction.open(Transaction.getCurrentOpenedTransaction())) {
          extractable = itemHandler.extract(i, itemHandler.getResource(i), 1, probe);
      }
      if (extractable > 0) {
          return true;
      }
      ```
  - 未新增 import、未改公开签名、未加自定义 helper：最终文件与 `origin/26.2` **逐字节一致**（hash `84aee7228bed12f4bb90d8e70d83a474da351817`），后续从 `26.2` 再回合/比较该文件零分叉。
  - 行为：无外层事务时 `getCurrentOpenedTransaction()` 返回 `null` → `open(null)` 开根事务 → 关闭未 commit 即回滚、`currentDepth` 归 `-1`；有外层事务时开 `depth + 1` 嵌套子事务 → 关闭只回滚本次试抽，外层事务保持 `OPEN` 可正常自行 commit/abort。只读槽 `extract` 返回 0 仍返回 `false`。
- `src/test/java/com/tacz/guns/api/item/ammo/AmmoSourceRegistryTest.java`（新增 JUnit 5 测试，**6 个用例**）：
  1. `hasAmmoDoesNotConsumeAmmoOrLeakRootTransaction`：连续查询不改数量、`Lifecycle.NONE`，随后 `openRoot()` 成功。
  2. `hasAmmoOnSeparateThreadLeavesNoRootTransaction`：独立线程（命名 `"Render thread"`）重复查询 + `openRoot()` 不抛异常。
  3. `hasAmmoInsideOuterTransactionUsesNestedRollback`：外层事务分别走 abort 与 commit，验证只回滚试抽、不干扰外层。
  4. `readOnlySlotReturnsFalseWithoutLeakingTransaction`：只读槽（`extract` 返回 0）返回 `false` 且不残留事务。
  5. `throwingExtractStillRollsBackAndClosesTransaction`：`extract` 抽取后抛异常时回滚已抽数量并关闭事务。
  6. `repeatedProbesThenConsumeAmmoDebitsExactAmount`：对齐 `26.2` `TransactionProbe` 第 5 场景——连续查两次后真实调用 `consumeAmmo(..., 2)`：查询不扣弹，扣弹恰好扣 2（3 余 1），`Lifecycle.NONE`，之后再查仍正常。覆盖这 6 个用例后已完整覆盖 `26.2` 热修的 5 类回归场景并超出（另含真实 NeoForge `ItemStacksResourceHandler` 与线程并发/跨线程隔离验证）。
  - `TestAmmoItem`：`Item.Properties().setId(ResourceKey.create(Registries.ITEM, ...))` 构造；`@BeforeAll` 经 `unfreeze(false)` → `Registry.register` → `freeze()` → `bindComponents(...)` 绑定测试物品；测试栈设 `DataComponents.CUSTOM_NAME` 非空补丁。`TestAmmoItem.isAmmoOfGun` 恒返回 `true`，避免依赖 unitTest 中未加载枪包的 `TimelessAPI` 数据（真实 `AmmoItem` 的 `isAmmoOfGun` 依赖 `TimelessAPI.getCommonGunIndex`）。

## 5. 其它事务与库存代码审计（横向对比，防止同类低级错误残留）

全仓 `git grep` 检索 `Transaction`、`.extract(`、`.insert(` 并与 `origin/26.2` 对比：

| 位置 | 检查结果 | 与 `26.2` 对比 |
|---|---|---|
| 全仓 `Transaction.openRoot()` | 修复后全仓仅 **2 处** `openRoot()`：`AmmoSourceRegistry.consumeAmmo` 与 `GunSmithTableMenu.java:175`，均在 `try (Transaction ...)` 中正确关闭，**无其它裸 `openRoot()`** | 一致 |
| `AmmoSourceRegistry#consumeAmmo` | 单个根事务包裹，`extract` 用同一 `transaction`；一发没扣到直接 `return 0`（不 commit → 关闭回滚），成功 `transaction.commit()`（281 行），无泄漏 | 与 `origin/26.2` 完全一致（注：`26.3`/`26.4.1` 另有弹药盒替换嵌套子事务隔离优化，属另一项行为增强，非本 bug，本次不混入热修） |
| `GunSmithTableMenu.java:175-187` | 材料逐槽 `extract` 扣料，任一格 `extracted != requested` 直接 `return`（关闭即回滚，不部分扣料），扣足才 `transaction.commit()`；输出物品在事务关闭后发放 | 与 `origin/26.2` 相关行零差异，写法正确 |
| `AmmoStorageInventory.java` 及其 `NeoStorage` | 散装内部 API（`insert(stack, simulate)` 等）以显式 `simulate` 布尔控制、不写事务层；对外的 `ResourceHandler` 实现 `NeoStorage` 继承 `SnapshotJournal`，`insert`/`extract` 修改前先 `updateSnapshots(transaction)`，`createSnapshot`/`revertToSnapshot` 深拷贝槽位计数数组，`onRootCommit` 调 `changed()`；无裸开事务 | 与 `origin/26.2` 整文件 `git diff` 为 **0 行**（完全一致） |
| `AmmoStorageBlockEntity.java` | 调上面散装 API 的 `insert/extract(..., simulate)`，无直接事务调用 | — |

结论：同类「裸 `openRoot()` 未关闭」问题在仓库内**只有 `hasAmmo` 这一处**，无第二处残留。

## 6. 验证结果（已验证 vs 未实测）

**主证据：真实 NeoForge ModDevGradle `unitTest` 运行时（本机已实际执行）：**

- 构建环境：`D:\Dev\JDK\jdk-25`（Temurin `25.0.5.1`）+ 本地解压 Gradle `9.9.4`；ModDevGradle `2.0.144`、NeoForge `26.1.2.97`。
  仓库 `build.gradle` / `settings.gradle` / `gradle.properties` / `gradle-wrapper.properties` 均未改动；网络绕行全在仓库外
  临时 init 脚本（`Temp/qwenwork/init-repos.gradle`）：
  - `maven.neoforged.net`（本机 DNS 污染到 Meta `31.13.76.99` / `face:b00c`）→ `neoforged.forgecdn.net/releases` 与 `/mojang-meta`；
  - `libraries.minecraft.net` → BMCLAPI `/maven/`；Maven Central → 阿里云 `maven.aliyun.com/repository/central`；
  - `curse.maven` → 预先用 `curl` 下载并校验 zip/真实 POM（均无 `<dependencies>`）的本地 `file:///` 目录；
  - 外部 NeoFormRuntime 硬编码直连下载 `binarypatcher-4.0.12-fatjar.jar` → 用 MDG 公开 API `NeoFormRuntimeTask#addArtifactsToManifest(Configuration)`（独立 detached configuration 避免 `4.0.16` 版本合并覆盖 `4.0.12`）注入 manifest；
  - `-Dorg.gradle.java.installations.paths=D:\Dev\JDK\jdk-21,D:\Dev\JDK\jdk-25` + `auto-download=false` 使用本机 JDK 21，避免 Foojay 下载卡死。
- **原版代码对照（`git show HEAD` 的原版 `AmmoSourceRegistry.java` 临时换入，跑完立即恢复并核对 hash 仍为 `84aee722...`）**：
  - 对 5 个用例集：`tests="5" failures="5"`；对最终 6 个用例集再跑一次：`exit 1`，`tests="6" failures="6" errors="0" skipped="0"`。
  - 实测原版失败信息含：散弹 `3 → 2`、`4 → 3` 被误扣/未回滚，`Render thread` 路径误扣，以及
    `IllegalStateException: A root transaction of \`class com.tacz.guns.api.item.ammo.AmmoSourceRegistry\` is already active on this thread Thread[#3,Test worker,5,main] when ... tried to open.`
    （同线程后续 `openRoot` 连锁失败）。
- **最终对齐代码（与 `origin/26.2` 字节一致）跑 `clean test build check`**：`exit 0`，`BUILD SUCCESSFUL`（全新 clean 构建，47s）。
  - `AmmoSourceRegistryTest.xml`：`tests="6" skipped="0" failures="0" errors="0"`；
  - `ScriptManagerTest.xml`：`tests="5" skipped="0" failures="0" errors="0"`（共 11/11 通过）；
  - `check` 内全部自定义回归任务（`meshRenderPassTest`、`targetProfileTest`、`targetBlockEntitiesTest`、`workbenchRecipeValidationTest`、`carryOnPickupTest`、`carryOnTransformTest`、`clientActionTest`）通过。
  - 随后还原原版对照后再次跑 `build test`：`exit 0`。
- **产物核验**：`build/libs/tacz-1.2.0+neoforge.26.1.2.R1-hotfix.jar`（`jar` + `jarJar` 正常嵌入 `commons-math3` 与 `luaj-jse`）；
  直接读取 jar 内 `AmmoSourceRegistry.class` 二进制常量池含 `getCurrentOpenedTransaction`、不含旧版临时 helper 名，`javap -c` 核实
  `hasAmmo` 内部直接执行 `try` 事务探测逻辑。
- 版本一致性等价检查（Python 复刻 `check_release_consistency.sh` 各项断言，本机无 bash）通过，`scripts/tests/test_release_gate.py` 18 项通过，`git diff --check` 无空白问题，源文件无 BOM。

**仍未实测（不得视为已通过）：**

- **本机游戏内实机未运行**（含与 Powah 同包）——已产出最新对齐版 jar，可直接替换旧 jar 实测。
- 仓库 wrapper 默认 Gradle `9.2.1` 未运行（`services.gradle.org` 下载超时；用本地 `9.9.4` 跑通全部任务）。
- 姊妹分支 `26.2` 的同代码热修**有其实机复测证据**（见 `origin/26.2` 的 `AMMO_QUERY_TRANSACTION_HOTFIX_262_20261221.md` 与日志/截图），
  但那是 `26.2` 线环境的结果，不能冒充本机 `26.1.2` 实机实测。

## 7. 本次不改动的范围

- `consumeAmmo` 与 `GunSmithTableMenu` 的根事务写法（正确无泄漏，且与 `26.2` 一致）保持不动；不引入 `26.3` 的弹药盒替换隔离增强。
- 不移植 `2c9f9774` 里的 `26.2` 版本号 bump、README、`build.gradle` `sisterTransactionTest` 任务与 MC 桩文件：本线用真实 NeoForge `unitTest` 下的 JUnit `AmmoSourceRegistryTest` 覆盖同等且更多场景。
- `gradle.properties` 的 `mod_version` 未改动（保持 `1.2.0+neoforge.26.1.2.R1-hotfix`），按 AGENTS.md §1 无需改 README 三处版本行。
