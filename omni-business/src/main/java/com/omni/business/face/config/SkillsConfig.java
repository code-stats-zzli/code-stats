package com.omni.business.face.config;

import java.util.List;

public class SkillsConfig {

    private boolean enabled = true;
    private String dir = "./resources/skills";
    private List<String> extensions;
    private boolean recursive = true;
    private boolean prependToMergeFile = true;
    private boolean ignoreMissingDir = true;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getDir() {
        return dir;
    }

    public void setDir(String dir) {
        this.dir = dir;
    }

    public List<String> getExtensions() {
        return extensions;
    }

    public void setExtensions(List<String> extensions) {
        this.extensions = extensions;
    }

    public boolean isRecursive() {
        return recursive;
    }

    public void setRecursive(boolean recursive) {
        this.recursive = recursive;
    }

    public boolean isPrependToMergeFile() {
        return prependToMergeFile;
    }

    public void setPrependToMergeFile(boolean prependToMergeFile) {
        this.prependToMergeFile = prependToMergeFile;
    }

    public boolean isIgnoreMissingDir() {
        return ignoreMissingDir;
    }

    public void setIgnoreMissingDir(boolean ignoreMissingDir) {
        this.ignoreMissingDir = ignoreMissingDir;
    }
}
