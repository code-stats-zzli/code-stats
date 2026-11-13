package com.omni.business.assistance.projectanalysis.model;

import java.util.ArrayList;
import java.util.List;

/**
 * 项目级配置模型，持久化在项目根目录的 codestats.project.json 中。
 */
public class ProjectConfig {
    private String mainClass = "com.omni.Bootstrap";
    private String jdkPath = "";
    private String mvnPath = "mvn";
    private String classPath = "target/classes;lib/*";
    
    // 外部库（绝对路径或相对项目根路径的 jar）
    private List<String> externalLibraries = new ArrayList<>();
    
    // Maven 自动扫描出的依赖（用于运行时拼接）
    private List<String> mavenDependencies = new ArrayList<>();

    public String getMainClass() { return mainClass; }
    public void setMainClass(String mainClass) { this.mainClass = mainClass; }
    public String getJdkPath() { return jdkPath; }
    public void setJdkPath(String jdkPath) { this.jdkPath = jdkPath; }
    public String getMvnPath() { return mvnPath; }
    public void setMvnPath(String mvnPath) { this.mvnPath = mvnPath; }
    public String getClassPath() { return classPath; }
    public void setClassPath(String classPath) { this.classPath = classPath; }
    public List<String> getExternalLibraries() { return externalLibraries; }
    public void setExternalLibraries(List<String> externalLibraries) { this.externalLibraries = externalLibraries; }
    public List<String> getMavenDependencies() { return mavenDependencies; }
    public void setMavenDependencies(List<String> mavenDependencies) { this.mavenDependencies = mavenDependencies; }
}