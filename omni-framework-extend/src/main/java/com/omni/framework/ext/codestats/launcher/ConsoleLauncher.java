package com.omni.framework.ext.codestats.launcher;

import com.omni.framework.ext.codestats.config.Config;
import com.omni.framework.ext.codestats.pipeline.Pipeline;

public class ConsoleLauncher implements Launcher {
    @Override
    public void launch(Config config) {
        Pipeline.createDefault(config).execute(config.getRootDir());
    }
}