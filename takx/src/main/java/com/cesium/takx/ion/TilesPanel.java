package com.cesium.takx.ion;

import com.atakmap.map.layer.model.SceneLayer;
import com.cesium.tak.ion.EndpointCache;
import com.cesium.tak.ion.IonClient;
import com.cesium.tak.ion.IonException;
import com.cesium.tak.ion.IonServer;
import com.cesium.tak.ion.auth.IonOAuth;
import com.cesium.tak.ion.auth.LoopbackReceiver;
import com.cesium.tak.ion.http.UrlConnectionTransport;
import com.cesium.tak.ion.model.AssetEndpoint;
import com.cesium.tak.ion.model.AssetType;
import com.cesium.tak.ion.model.Attribution;
import com.cesium.tak.ion.proxy.TileProxy;
import com.cesium.tak.ion.util.Secret;
import gov.takx.api.layer.ITakLayerManager;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingWorker;
import java.awt.BorderLayout;
import java.awt.Desktop;
import java.net.URI;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/** One desktop session and one native terrain-relative scene at a time. */
final class TilesPanel extends JPanel {
    private final ITakLayerManager layers;
    private final JTextField assetId = new JTextField(22);
    private final JTextField tilesetUrl = new JTextField(22);
    private final JTextArea status = new JTextArea("Enter a tileset URL or sign in to Cesium ion.", 3, 24);
    private final JButton signIn = new JButton("Sign in with Cesium ion");
    private final JButton openAsset = new JButton("Open ion asset");
    private final JButton openUrl = new JButton("Open tileset URL");
    private final JButton remove = new JButton("Remove tileset");
    private final AtomicReference<LoopbackReceiver> receiver = new AtomicReference<>();
    private final SecureRandom random = new SecureRandom();
    private IonClient client;
    private LoadedScene active;
    private boolean busy;
    private volatile boolean closed;

    TilesPanel(ITakLayerManager layers) {
        super(new BorderLayout(8, 8));
        this.layers = layers;
        setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        JPanel form = new JPanel();
        form.setLayout(new BoxLayout(form, BoxLayout.Y_AXIS));
        signIn.setAlignmentX(LEFT_ALIGNMENT);
        remove.setAlignmentX(LEFT_ALIGNMENT);
        form.add(signIn);
        form.add(field("Cesium ion asset ID", assetId, openAsset));
        form.add(field("Tileset URL", tilesetUrl, openUrl));
        form.add(remove);
        add(form, BorderLayout.NORTH);

        status.setEditable(false);
        status.setLineWrap(true);
        status.setWrapStyleWord(true);
        status.setOpaque(false);
        add(status, BorderLayout.CENTER);

        signIn.addActionListener(event -> toggleSignIn());
        openAsset.addActionListener(event -> openIonAsset());
        openUrl.addActionListener(event -> openPublicTileset());
        remove.addActionListener(event -> {
            removeScene();
            status.setText("Tileset removed.");
        });
        assetId.addActionListener(event -> openAsset.doClick());
        tilesetUrl.addActionListener(event -> openUrl.doClick());
        updateControls();
    }

    private static JPanel field(String name, JTextField input, JButton action) {
        JPanel field = new JPanel(new BorderLayout(6, 4));
        field.setAlignmentX(LEFT_ALIGNMENT);
        field.setBorder(BorderFactory.createEmptyBorder(8, 0, 8, 0));
        JLabel label = new JLabel(name);
        label.setLabelFor(input);
        field.add(label, BorderLayout.NORTH);
        field.add(input, BorderLayout.CENTER);
        field.add(action, BorderLayout.EAST);
        return field;
    }

    private void toggleSignIn() {
        if (client != null) {
            if (active != null && active.proxy() != null) removeScene();
            client = null;
            status.setText("Signed out of Cesium ion.");
            updateControls();
            return;
        }
        submit("Complete sign-in in your browser.", this::signIn, signedIn -> {
            if (!closed) {
                client = signedIn;
                status.setText("Signed in. Enter a 3D Tiles asset ID.");
            }
        });
    }

    private IonClient signIn() throws Exception {
        IonServer server = IonServer.cloud();
        String clientId = System.getProperty("cesium.ion.clientId", "2438");
        IonOAuth.Session session = IonOAuth.start(clientId, server, random);
        try (LoopbackReceiver callback = new LoopbackReceiver(IonOAuth.CALLBACK_PORT)) {
            receiver.set(callback);
            if (closed) throw new IllegalStateException("The panel is closed.");
            Desktop.getDesktop().browse(session.authorizeUrl());
            String target = callback.await(IonOAuth.CALLBACK_PATH,
                    "<p>Return to TAKX to finish signing in.</p>", 180_000);
            if (target == null) throw new IllegalStateException("Sign-in timed out.");
            var transport = new UrlConnectionTransport();
            Secret token = Secret.of(session.exchange(transport, IonOAuth.tokenEndpoint(IonServer.CLOUD_API_URL),
                    session.codeFrom(target)));
            IonClient signedIn = new IonClient(server, token, transport);
            signedIn.me();
            return signedIn;
        } finally {
            receiver.set(null);
        }
    }

    private void openIonAsset() {
        long id;
        try {
            id = Long.parseLong(assetId.getText().trim());
            if (id <= 0) throw new NumberFormatException();
        } catch (NumberFormatException invalid) {
            status.setText("Enter a positive Cesium ion asset ID.");
            return;
        }
        IonClient session = client;
        submit("Opening ion asset " + id + "…", () -> ionScene(session, id), this::showScene);
    }

    private LoadedScene ionScene(IonClient session, long id) throws Exception {
        EndpointCache endpoints = new EndpointCache(session);
        AssetEndpoint endpoint = endpoints.get(id);
        if (endpoint instanceof AssetEndpoint.External3DTiles external && external.isGooglePhotorealistic()) {
            throw new IllegalStateException("The TAKX renderer's disk cache prevents live Google Maps use.");
        }
        if (endpoint.kind() != AssetEndpoint.Kind.ION_HOSTED || endpoint.type() != AssetType.TILES_3D) {
            throw new IllegalStateException("Choose an ion-hosted 3D Tiles asset.");
        }
        String credits = endpoint.attributions().stream().map(Attribution::plainText)
                .filter(credit -> !credit.isBlank()).distinct().collect(Collectors.joining("; "));
        byte[] key = new byte[24];
        random.nextBytes(key);
        TileProxy proxy = new TileProxy(new TileProxy.EndpointSource() {
            @Override
            public AssetEndpoint endpoint(long assetId) throws IonException {
                return endpoints.get(assetId);
            }

            @Override
            public void invalidate(long assetId, AssetEndpoint stale) {
                endpoints.invalidate(assetId, stale);
            }
        }, new UrlConnectionTransport(), Base64.getUrlEncoder().withoutPadding().encodeToString(key));
        try {
            proxy.start(0, 6);
            proxy.register(id);
            return LoadedScene.open(proxy.rootUrl(endpoint), "Cesium ion asset " + id, credits, proxy);
        } catch (Exception | LinkageError failure) {
            proxy.close();
            throw failure;
        }
    }

    private void openPublicTileset() {
        URI uri;
        try {
            uri = URI.create(tilesetUrl.getText().trim());
            if (!("http".equals(uri.getScheme()) || "https".equals(uri.getScheme())) || uri.getHost() == null
                    || uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
                    || !uri.getPath().endsWith("/tileset.json") || "tile.googleapis.com".equalsIgnoreCase(uri.getHost())) {
                throw new IllegalArgumentException();
            }
        } catch (IllegalArgumentException invalid) {
            status.setText("Enter a public HTTP or HTTPS URL ending in /tileset.json.");
            return;
        }
        submit("Opening tileset…", () -> LoadedScene.open(uri.toASCIIString(), "3D Tiles", "", null),
                this::showScene);
    }

    private <T> void submit(String message, Callable<T> work, Consumer<T> present) {
        busy = true;
        status.setText(message);
        updateControls();
        new SwingWorker<T, Void>() {
            @Override
            protected T doInBackground() throws Exception {
                return work.call();
            }

            @Override
            protected void done() {
                try {
                    present.accept(get());
                } catch (ExecutionException failed) {
                    if (!closed) {
                        Throwable cause = failed.getCause();
                        status.setText(cause instanceof IonException || cause instanceof IllegalStateException
                                ? cause.getMessage() : "The tileset or sign-in service could not be opened.");
                    }
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                } finally {
                    busy = false;
                    updateControls();
                }
            }
        }.execute();
    }

    private void showScene(LoadedScene next) {
        if (closed) {
            next.close();
            return;
        }
        try {
            removeScene();
            layers.addLayer(next.scene());
            active = next;
        } catch (RuntimeException | LinkageError failure) {
            layers.removeLayer(next.scene());
            next.close();
            status.setText("TAKX could not attach this 3D layer.");
            return;
        }
        status.setText(next.scene().getName() + " loaded. Navigate to its coverage area."
                + (next.credits().isBlank() ? "" : "\n" + next.credits()));
    }

    private void removeScene() {
        LoadedScene previous = active;
        active = null;
        if (previous != null) {
            try {
                layers.removeLayer(previous.scene());
            } finally {
                previous.close();
            }
        }
        updateControls();
    }

    private void updateControls() {
        signIn.setText(client == null ? "Sign in with Cesium ion" : "Sign out");
        signIn.setEnabled(!busy && !closed);
        openAsset.setEnabled(!busy && !closed && client != null);
        openUrl.setEnabled(!busy && !closed);
        remove.setEnabled(!busy && !closed && active != null);
    }

    void close() {
        closed = true;
        LoopbackReceiver callback = receiver.getAndSet(null);
        if (callback != null) {
            try {
                callback.close();
            } catch (java.io.IOException ignored) {
                // The browser callback may already have finished.
            }
        }
        client = null;
        removeScene();
    }

    private record LoadedScene(SceneLayer scene, String credits, TileProxy proxy) {
        static LoadedScene open(String url, String name, String credits, TileProxy proxy) {
            SceneLayer scene = new SceneLayer(name, null);
            try {
                scene.add(url);
                if (!scene.contains(url)) throw new IllegalStateException("TAKX could not read the tileset root.");
                return new LoadedScene(scene, credits, proxy);
            } catch (RuntimeException | LinkageError failure) {
                scene.shutdown();
                throw failure;
            }
        }

        void close() {
            try {
                scene.shutdown();
            } finally {
                if (proxy != null) proxy.close();
            }
        }
    }
}
