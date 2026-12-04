package com.cesium.takx.ion;

import gov.takx.api.layer.ITakLayerManager;
import gov.takx.api.plugin.annotations.AppPlugin;
import gov.takx.api.plugin.annotations.PluginDescriptor;
import gov.takx.api.plugin.annotations.PluginSpecification;
import gov.takx.api.plugin.app.AAppPlugin;
import gov.takx.api.plugin.support.SupportedPlatformVersion;
import gov.takx.api.ui.ComponentPosition;
import gov.takx.api.ui.IUISpaceManager;
import gov.takx.platform.ui.ComponentDescriptorBuilder;
import jakarta.inject.Inject;

import javax.swing.SwingUtilities;
import java.lang.reflect.InvocationTargetException;

@AppPlugin(
        spec = @PluginSpecification(
                family = "com.cesium.takx",
                type = "Cesium ion",
                version = "0.1.0-SNAPSHOT",
                minimumSupportedVersion = SupportedPlatformVersion.V5_8,
                iconPath = "/cesium_ion_logo.png"),
        descriptor = @PluginDescriptor(
                name = "Cesium ion",
                description = "Open 3D Tiles from Cesium ion or a tileset URL",
                longDescription = "Open Cesium ion 3D Tiles and MANET-hosted tilesets in the TAKX globe."))
public class CesiumIonPlugin extends AAppPlugin {
    private final IUISpaceManager ui;
    private final ITakLayerManager layers;
    private TilesPanel panel;

    @Inject
    public CesiumIonPlugin(IUISpaceManager ui, ITakLayerManager layers) {
        this.ui = ui;
        this.layers = layers;
    }

    @Override
    public void start() {
        onEdt(() -> {
            if (panel == null) {
                TilesPanel candidate = new TilesPanel(layers);
                var descriptor = new ComponentDescriptorBuilder(candidate, "Cesium ion")
                        .setComponentPosition(ComponentPosition.RIGHT)
                        .setIcon(getClass().getResource("/cesium_ion_logo.png"))
                        .build();
                ui.addComponent(descriptor, candidate);
                panel = candidate;
            }
            ui.showComponent(panel);
        });
    }

    @Override
    public void stop() {
        onEdt(() -> {
            TilesPanel previous = panel;
            panel = null;
            if (previous != null) {
                try {
                    previous.close();
                } finally {
                    ui.removeComponent(previous);
                }
            }
        });
    }

    @Override
    public void shutdown() {
        stop();
    }

    private static void onEdt(Runnable action) {
        if (SwingUtilities.isEventDispatchThread()) {
            action.run();
            return;
        }
        try {
            SwingUtilities.invokeAndWait(action);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(interrupted);
        } catch (InvocationTargetException failed) {
            throw new IllegalStateException(failed.getCause());
        }
    }
}
