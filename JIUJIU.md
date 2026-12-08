# MoreFoWorld 1.16.0-jiujiu-respawnfix3（测试服线）

来源：33444dirge/MoreFoWorld，jiujiu 分支 a417406；保留本地已运行 respawnfix2 的 EntityAddToWorldEvent 兼容。已核对 2026-12-08 远端：master e9267e1 已转向26.3，故本次继续26.2分线；仅移植上游273006c的Canvas可选卸载桥接以避免重复API覆盖。不是26.3全量移植。

目标：Shiroha/Folia 26.2-DEV-f44c27e、Java25、MythicDungeons 2.0.1-SNAPSHOT的已核对公开API。普通世界规则、传送门与命令沿用原功能。新增dungeon-respawn.yml控制可选兼容；仅活动副本接管死亡，不接管奖励/背包/生命结算。

副本死亡先暂存完整原生RespawnConfig（包含forced标记）并写入玩家PDC恢复标记，再临时指定副本检查点（生命耗尽用MD入本前位置）。Shiroha PostPlayerRespawnEvent恢复原重生点，并在MD未收到兼容事件时转发其公开Folia完成方法；玩家实体线程至少1tick后teleportAsync精确校正。退出/断线/停用取消待执行任务；重进/热加载恢复未清理标记。持久化标记只记录原生坐标与设置，不写背包或世界数据。接口不兼容时不启用可选模块并记录错误。

构建：Gradle Wrapper / Java25。dependencies/MythicDungeons-api.jar是用户本机原插件输入，仅供compile/test，未修改、未打入成品，不能作为本插件源码或安装成果；GitHub不上传该JAR，使用者自行提供合法副本。源码ZIP可含该必要输入。源码及测试须读取匹配核心的shiroha-api与shiroha-server；可由参数指定，不改JAR字节码。

```powershell
.\gradlew.bat clean build "-PfoliaDevBundleVersion=26.2.build.7-beta" "-PrespawnApiJar=D:/deps/shiroha-api.jar" "-PtargetServerJar=D:/deps/shiroha-server.jar"
```

Windows测试运行依赖路径请使用ASCII目录，避免Java测试工作进程参数文件中文路径失效。shadowJar产物为build/libs/MoreFoWorld-1.16.0-jiujiu-respawnfix3-all.jar，部署统一命名MoreFoWorld.jar；其余无all的薄JAR不是安装成果。

范围：作者维护分支加本次源码修改，非MythicDungeons作者源码。已编译及18项回归测试通过，同核心隔离服协议角色已验证连续死亡同实例重生、生命耗尽退出、原个人重生点恢复、7件测试物品与12级经验在剩余生命复活时保留。协议数据使用26.1结构并声明26.2协议776，已成功解码该范围；不等于真人画面/全部客户端交互或高并发验收。测试服最终加载与真人复测另见部署测试说明，不混入本源码工程。
