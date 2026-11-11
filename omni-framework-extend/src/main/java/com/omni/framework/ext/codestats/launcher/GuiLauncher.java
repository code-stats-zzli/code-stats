package com.omni.framework.ext.codestats.launcher;

import com.omni.framework.ext.codestats.config.Config;
import com.omni.framework.ext.codestats.gui.CodeStatsGUI;

public class GuiLauncher implements Launcher {
    @Override
    public void launch(Config config) {
        // 在事件分发线程中启动GUI
        javax.swing.SwingUtilities.invokeLater(() -> {
            new CodeStatsGUI().setVisible(true);
        });
    }
}