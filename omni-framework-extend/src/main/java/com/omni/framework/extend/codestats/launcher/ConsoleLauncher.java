package com.omni.framework.extend.codestats.launcher;

import com.omni.framework.extend.codestats.config.Config;
import com.omni.framework.extend.codestats.pipeline.Pipeline;

public class ConsoleLauncher implements Launcher {
    @Override
    public void launch(Config config) {
        Pipeline.createDefault(config).execute(config.getRootDir());
    }
}