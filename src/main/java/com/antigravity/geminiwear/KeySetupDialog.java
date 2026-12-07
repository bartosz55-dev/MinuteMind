package com.antigravity.geminiwear;

import android.app.Activity;
import android.app.Dialog;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.view.WindowManager;
import android.view.View;
import android.widget.TextView;

import java.io.IOException;
import java.io.InputStream;
import java.net.Inet4Address;
import java.security.GeneralSecurityException;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.spec.ECGenParameterSpec;
import java.util.function.Consumer;
import java.util.function.Function;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.security.auth.x500.X500Principal;

final class KeySetupDialog {
    private static final long SESSION_MS = 3 * 60 * 1000;
    private static final String TLS_ALIAS = "geminiwear_local_setup_tls";

    private final Activity activity;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Dialog dialog;
    private final TextView status;
    private final Consumer<KeySetupServer.Setup> onSetup;
    private final Function<String, byte[]> catalog;
    private final KeySetupServer.InstructionEditor instructionEditor;
    private KeySetupServer server;
    private boolean closed;

    KeySetupDialog(Activity activity, String providerName, Consumer<KeySetupServer.Setup> onSetup,
                   Runnable keyboard, Function<String, byte[]> catalog) {
        this(activity, providerName, onSetup, keyboard, catalog, null);
    }

    KeySetupDialog(Activity activity, String title, KeySetupServer.InstructionEditor instructionEditor) {
        this(activity, title, null, null, null, instructionEditor);
    }

    private KeySetupDialog(Activity activity, String title, Consumer<KeySetupServer.Setup> onSetup,
                           Runnable keyboard, Function<String, byte[]> catalog,
                           KeySetupServer.InstructionEditor instructionEditor) {
        this.instructionEditor = instructionEditor;
        this.activity = activity;
        this.onSetup = onSetup;
        this.catalog = catalog;
        dialog = new Dialog(activity, R.style.AppTheme) {
            @Override
            public boolean dispatchGenericMotionEvent(android.view.MotionEvent event) {
                return ViewMotionHelper.scrollWithCrown(findViewById(R.id.setupScroll), event)
                        || super.dispatchGenericMotionEvent(event);
            }
        };
        dialog.setContentView(R.layout.dialog_key_setup);
        dialog.getWindow().setBackgroundDrawable(WatchTheme.load(activity).backdrop(activity));
        ((TextView) dialog.findViewById(R.id.setupTitle)).setText(title);
        status = dialog.findViewById(R.id.setupStatus);
        View keyboardButton = dialog.findViewById(R.id.setupKeyboard);
        if (keyboard == null) {
            keyboardButton.setVisibility(View.GONE);
        } else {
            keyboardButton.setOnClickListener(v -> {
                dismiss();
                keyboard.run();
            });
        }
        dialog.findViewById(R.id.setupBack).setOnClickListener(v -> dismiss());
        dialog.setOnDismissListener(window -> stopServer());
    }

    void show() {
        dialog.show();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        main.postDelayed(() -> endSession("Sesja wygasła. Otwórz stronę ponownie z ustawień zegarka."), instructionEditor == null ? SESSION_MS : 10 * 60 * 1000);
        new Thread(this::runServer, "key-setup").start();
    }

    void dismiss() {
        stopServer();
        dialog.dismiss();
    }

    private void runServer() {
        Inet4Address address = wifiAddress();
        if (address == null) {
            main.post(() -> endSession("Połącz zegarek z Wi-Fi i otwórz stronę ponownie."));
            return;
        }

        boolean editing = instructionEditor != null;
        try (InputStream asset = activity.getAssets().open(editing ? "instructions.html" : "key_setup.html");
             InputStream script = activity.getAssets().open(editing ? "instructions.js" : "model_setup.js");
             KeySetupServer setup = new KeySetupServer(tlsContext(), address, readAsset(asset), ApiKeyStore::isValidKey,
                     readAsset(script), catalog, instructionEditor)) {
            synchronized (this) {
                if (closed) return;
                server = setup;
            }
            main.post(() -> {
                if (!isOpen()) return;
                status.setText(R.string.key_setup_wifi);
                ((TextView) dialog.findViewById(R.id.setupUrl)).setText(setup.url());
                ((TextView) dialog.findViewById(R.id.setupCode)).setText(setup.code());
                dialog.findViewById(R.id.setupDetails).setVisibility(View.VISIBLE);
                dialog.findViewById(R.id.setupCert).setVisibility(View.VISIBLE);
            });
            KeySetupServer.Setup result = setup.receiveSetup();
            main.post(() -> {
                if (!isOpen()) return;
                if (result == null) {
                    endSession("Za dużo prób. Otwórz nową stronę z ustawień zegarka.");
                } else {
                    dismiss();
                    onSetup.accept(result);
                }
            });
        } catch (IOException | GeneralSecurityException e) {
            main.post(() -> endSession("Strona jest niedostępna. Otwórz ją ponownie z ustawień zegarka."));
        }
    }

    private Inet4Address wifiAddress() {
        ConnectivityManager manager = activity.getSystemService(ConnectivityManager.class);
        if (manager == null) return null;
        for (Network network : manager.getAllNetworks()) {
            NetworkCapabilities capabilities = manager.getNetworkCapabilities(network);
            if (capabilities == null || !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) continue;
            LinkProperties properties = manager.getLinkProperties(network);
            if (properties == null) continue;
            for (LinkAddress link : properties.getLinkAddresses()) {
                if (link.getAddress() instanceof Inet4Address && !link.getAddress().isLoopbackAddress()) {
                    return (Inet4Address) link.getAddress();
                }
            }
        }
        return null;
    }

    private static byte[] readAsset(InputStream input) throws IOException {
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[2048];
        int length;
        while ((length = input.read(buffer)) != -1) bytes.write(buffer, 0, length);
        return bytes.toByteArray();
    }

    private static synchronized SSLContext tlsContext() throws GeneralSecurityException, IOException {
        KeyStore android = KeyStore.getInstance("AndroidKeyStore");
        android.load(null);
        if (!android.containsAlias(TLS_ALIAS)) {
            KeyPairGenerator generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore");
            generator.initialize(new KeyGenParameterSpec.Builder(TLS_ALIAS, KeyProperties.PURPOSE_SIGN)
                    .setAlgorithmParameterSpec(new ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256,
                            KeyProperties.DIGEST_SHA384, KeyProperties.DIGEST_SHA512)
                    .setCertificateSubject(new X500Principal("CN=GeminiWear"))
                    .build());
            generator.generateKeyPair();
        }
        KeyManagerFactory managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        managers.init(android, null);
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(managers.getKeyManagers(), null, null);
        return context;
    }

    private synchronized boolean isOpen() {
        return !closed && dialog.isShowing();
    }

    private void endSession(String message) {
        if (!isOpen()) return;
        stopServer();
        status.setText(message);
        dialog.findViewById(R.id.setupDetails).setVisibility(View.GONE);
        dialog.findViewById(R.id.setupCert).setVisibility(View.GONE);
        dialog.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private synchronized void stopServer() {
        closed = true;
        main.removeCallbacksAndMessages(null);
        if (server != null) {
            server.close();
            server = null;
        }
    }
}
