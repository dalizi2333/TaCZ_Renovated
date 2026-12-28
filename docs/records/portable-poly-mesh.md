# TaCZ 26.1.2 部件烘焙模块

沿用当前分支 PolyMesh 的局部坐标、UV、法线、反绕序及三角形填充规则。解析和烘焙移至 model 子工程。未引入新的 Minecraft 或 NeoForge API。

- 模组入口 PolyMesh#PolyMesh(JsonObject,float,float,float[]) 保留，读取 MeshyConfig 三个开关后交给 PolyMeshData。原有 compile 和 writeRaw 提交仍在客户端。
- model/src/main/java/com/tacz/guns/compat/meshloader/core/PartModel.java 中 PartModel#read(Reader) 接收一份明文几何，使用默认开关提取 poly_mesh。部件位置相对各自 pivot，不处理完整枪包、附件、动画或玩家状态。
- 同目录 PolyMeshData#writeTriangles(ByteBuffer,int) 使用原加载器四边形次序。每个顶点 36 字节，输出到宿主提供的本机字节序缓冲区。宿主负责纹理、部件变换和绘制。
- 独立 model 工程的 jar 任务在 Java 21 目标上编译。自制齿轮实测 3 个部件，396 个三角形顶点。模组本机验证使用 NeoForge 26.1.2.126 和本地依赖缓存，未复测默认 26.1.2.97 或实际游戏画面。
