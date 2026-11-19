/* ============================================================
 * OmniCode · modules/ide/ide-service.js
 * IDE 功能域数据访问：文件读取/保存、Maven 编译打包、运行、任务日志、JDK 列表。
 * 复用项目已有的 /project/api 接口，不碰 DOM。
 * ============================================================ */
(function (OC) {
    'use strict';
    var http = OC.http;

    OC.services.ide = {
        /** 读取文件全文（project/api/file/read?path=） */
        readFile: function (path) {
            return http.get('/project/api/file/read?path=' + encodeURIComponent(path));
        },

        /** 保存文件（project/api/file/save  body: {path, content}） */
        saveFile: function (path, content) {
            return http.post('/project/api/file/save', { path: path, content: content });
        },

        /** 读取 pom.xml 并解析项目坐标与模块（用于右栏"当前项目"展示） */
        loadPom: function () {
            return this.readFile('pom.xml').then(function (d) {
                var xml = (d && d.content) || '';
                return OC.services.ide.parsePom(xml);
            }).catch(function () { return null; });
        },

        /** 轻量解析 pom：去掉 parent 块后取自身坐标，并收集 modules */
        parsePom: function (xml) {
            var body = String(xml || '').replace(/<parent>[\s\S]*?<\/parent>/gi, '');
            function pick(tag) {
                var m = new RegExp('<' + tag + '>\\s*([^<]+)\\s*<\/' + tag + '>', 'i').exec(body);
                return m ? m[1].trim() : '';
            }
            var modules = [];
            var mm = /<modules>([\s\S]*?)<\/modules>/i.exec(xml);
            if (mm) {
                var re = /<module>\s*([^<]+)\s*<\/module>/gi, m;
                while ((m = re.exec(mm[1]))) modules.push(m[1].trim());
            }
            var artifactId = pick('artifactId');
            return {
                groupId: pick('groupId'),
                artifactId: artifactId,
                version: pick('version'),
                name: pick('name') || artifactId,
                modules: modules
            };
        },

        /** 执行 Maven 命令（异步任务，返回 taskId）
         *  mavenDir 为 mvn 可执行文件所在的 bin 目录；留空则用 PATH 中的 mvn。 */
        maven: function (rootDir, command, javaHome, mavenDir) {
            var bin = (mavenDir || '').trim().replace(/[\\/]+$/, '');
            var last = bin.split(/[\\/]/).pop().toLowerCase();
            var mvnBin = bin ? ('"' + bin + (last === 'bin' ? '/mvn' : '/bin/mvn') + '"') : 'mvn';
            var fullCmd = mvnBin + ' ' + (command || '');
            return http.post('/project/api/maven/run', {
                rootDir: rootDir, command: fullCmd, javaHome: javaHome || ''
            });
        },

        /** 运行 Java 主类（异步任务） */
        runJava: function (rootDir, classPath, mainClass, javaHome) {
            return http.post('/project/api/java/run', {
                rootDir: rootDir, classPath: classPath, mainClass: mainClass, javaHome: javaHome || ''
            });
        },

        /** 通用命令执行（workbench exec，用于 mvn -v 等自定义命令） */
        exec: function (cmd, cwd, timeout) {
            return http.post('/workbench/api/exec', {
                cmd: cmd, cwd: cwd || '', timeout: timeout || 120
            });
        },

        /** 查询异步任务日志 */
        taskLog: function (taskId) {
            return http.get('/project/api/task/log?taskId=' + encodeURIComponent(taskId));
        },

        /** JDK 列表 */
        jdkList: function () {
            return http.get('/project/api/jdk/list');
        }
    };
})(window.OC);
