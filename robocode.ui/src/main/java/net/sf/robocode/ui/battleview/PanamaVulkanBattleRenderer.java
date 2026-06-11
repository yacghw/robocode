package net.sf.robocode.ui.battleview;

import net.sf.robocode.io.Logger;
import net.sf.robocode.ui.renderframe.proto.RenderFrame;

import java.awt.GraphicsEnvironment;
import java.awt.image.BufferedImage;

/**
 * Optional same-process rcvulkand renderer called through Project Panama.
 */
final class PanamaVulkanBattleRenderer {

    private static final String ENABLED_PROPERTY = "render.pipeline.panama.vulkan.enabled";

    private final PanamaVulkanBridge bridge = new PanamaVulkanBridge();
    private final boolean configuredEnabled;

    private boolean active;
    private boolean unavailableLogged;
    private boolean availableLogged;

    PanamaVulkanBattleRenderer() {
        this.configuredEnabled = Boolean.parseBoolean(System.getProperty(ENABLED_PROPERTY, "false"));
    }

    boolean isConfiguredEnabled() {
        return configuredEnabled;
    }

    BufferedImage render(RenderFrame frame) {
        if (!configuredEnabled || GraphicsEnvironment.isHeadless()) {
            return null;
        }
        if (!ensureRenderer()) {
            return null;
        }
        if (bridge.render(frame)) {
            active = true;
            logAvailable(frame.getViewWidth(), frame.getViewHeight());
            return bridge.getFrameImage();
        }

        logUnavailable(bridge.getLastError());
        deactivate();
        return null;
    }

    void deactivate() {
        bridge.close();
        active = false;
    }

    private boolean ensureRenderer() {
        if (active) {
            return true;
        }

        if (!bridge.open()) {
            logUnavailable(bridge.getLastError());
            return false;
        }

        active = true;
        return true;
    }

    private void logUnavailable(String message) {
        if (unavailableLogged) {
            return;
        }
        unavailableLogged = true;
        Logger.logMessage("Panama Vulkan render path unavailable; using Java2D fallback. " + message);
    }

    private void logAvailable(int width, int height) {
        if (availableLogged) {
            return;
        }
        availableLogged = true;
        Logger.logMessage("Panama Vulkan render path active: " + width + "x" + height);
    }
}
