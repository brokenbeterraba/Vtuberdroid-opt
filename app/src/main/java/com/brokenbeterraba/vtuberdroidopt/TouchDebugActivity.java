package com.brokenbeterraba.vtuberdroidopt;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import rikka.shizuku.Shizuku;

/**
 * Optional touch-coordinate bridge. The user starts Shizuku manually with
 * Wireless debugging; this Activity only requests Shizuku permission and
 * binds the helper running under ADB UID 2000.
 */
public final class TouchDebugActivity extends Activity {
    private static final int REQUEST_SHIZUKU_PERMISSION = 701;
    private static final String SHIZUKU_PACKAGE = "moe.shizuku.privileged.api";

    private TextView status;
    private ITouchDebugService touchService;
    private boolean bindRequested;
    private boolean startRequested;

    private final Shizuku.OnBinderReceivedListener binderReceivedListener =
            () -> runOnUiThread(() -> setStatus("Shizuku conectado. Toque em iniciar captura ADB."));
    private final Shizuku.OnBinderDeadListener binderDeadListener =
            () -> runOnUiThread(() -> {
                touchService = null;
                bindRequested = false;
                setStatus("A conexão com Shizuku foi perdida. Reinicie Shizuku e conecte novamente.");
            });
    private final Shizuku.OnRequestPermissionResultListener permissionResultListener =
            (requestCode, grantResult) -> {
                if (requestCode != REQUEST_SHIZUKU_PERMISSION) return;
                if (grantResult == PackageManager.PERMISSION_GRANTED) {
                    setStatus("Permissão ADB concedida. Conectando o leitor de toque…");
                    bindAndStartCapture();
                } else {
                    setStatus("Permissão do Shizuku negada. A captura continua desligada.");
                }
            };

    private final Shizuku.UserServiceArgs userServiceArgs =
            new Shizuku.UserServiceArgs(new ComponentName(
                    BuildConfig.APPLICATION_ID, TouchInputUserService.class.getName()))
                    .tag("VtuberDroidTouchInput")
                    .daemon(false)
                    .processNameSuffix("touchinput")
                    .debuggable(BuildConfig.DEBUG)
                    .version(BuildConfig.VERSION_CODE);

    private final ITouchDebugCallback.Stub touchCallback = new ITouchDebugCallback.Stub() {
        @Override
        public void onTouch(float gazeX, float gazeY, boolean fingerDown) {
            Intent update = new Intent(OverlayService.ACTION_TOUCH_GAZE);
            update.setPackage(getPackageName());
            update.putExtra("gaze_x", gazeX);
            update.putExtra("gaze_y", gazeY);
            sendBroadcast(update);
        }

        @Override
        public void onStatus(String state, String detail) {
            runOnUiThread(() -> setStatus(state + "\n" + detail));
        }
    };

    private final ServiceConnection serviceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            touchService = ITouchDebugService.Stub.asInterface(binder);
            bindRequested = true;
            if (startRequested) startRemoteCapture();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            touchService = null;
            bindRequested = false;
            setStatus("O serviço de leitura ADB foi desconectado.");
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
        Shizuku.addBinderReceivedListenerSticky(binderReceivedListener);
        Shizuku.addBinderDeadListener(binderDeadListener);
        Shizuku.addRequestPermissionResultListener(permissionResultListener);
        refreshConnectionStatus();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (startRequested && touchService != null) {
            try {
                int rotation = getWindowManager().getDefaultDisplay().getRotation();
                setStatus("Orientação alterada. Atualizando a leitura de coordenadas…");
                touchService.startCapture(touchCallback, rotation);
            } catch (Exception error) {
                setStatus("Falha ao atualizar a orientação da captura: " + error.getMessage());
            }
        }
    }

    private void buildUi() {
        int pad = dp(16);
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);
        root.setBackgroundColor(android.graphics.Color.rgb(248, 247, 250));
        scroll.addView(root);

        TextView title = new TextView(this);
        title.setText("Depuração Wi-Fi • olhar por toque");
        title.setTextSize(22);
        title.setTextColor(android.graphics.Color.rgb(38, 31, 46));
        root.addView(title);

        addNote(root, "Recurso opcional. Ele não injeta toques: apenas lê as coordenadas do digitalizador usando getevent no processo ADB do Shizuku e envia a posição para o olhar Live2D. As coordenadas ficam somente em memória e não são gravadas em arquivo.");

        if (Build.VERSION.SDK_INT >= 30) {
            addNote(root, "Android 11 ou superior: ative Opções do desenvolvedor → Depuração sem fio. Abra Shizuku, faça o pareamento com o código mostrado pelo Android e toque em Iniciar. Depois volte aqui e inicie a captura.");
        } else {
            addNote(root, "Android 10: esta versão não oferece o pareamento nativo de Depuração sem fio. Para iniciar Shizuku, use ADB por um computador/USB (ou outro método suportado pelo Shizuku). Depois volte aqui e inicie a captura.");
        }

        addNote(root, "Antes de começar, ative “Olhar acompanha onde toco na tela” na tela principal e mantenha o personagem flutuante ativo. O acesso só começa quando você pressionar o botão abaixo.");
        addNote(root, "Privacidade: enquanto a captura estiver ativa, posições de toque em outros aplicativos e teclados também podem ser observadas. Não digite senhas, PINs ou dados sensíveis durante a captura. As posições não são gravadas; pare a captura assim que terminar.");

        Button openShizuku = button("Abrir / instalar Shizuku");
        openShizuku.setOnClickListener(v -> openShizuku());
        root.addView(openShizuku);

        Button wireless = button(Build.VERSION.SDK_INT >= 30
                ? "Abrir Opções do desenvolvedor (Depuração sem fio)"
                : "Abrir Opções do desenvolvedor");
        wireless.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS));
            } catch (Exception error) {
                setStatus("Não foi possível abrir as opções do desenvolvedor: " + error.getMessage());
            }
        });
        root.addView(wireless);

        Button start = button("Conectar e iniciar captura ADB");
        start.setOnClickListener(v -> requestCaptureStart());
        root.addView(start);

        Button stop = button("Parar captura e desconectar");
        stop.setOnClickListener(v -> stopCapture());
        root.addView(stop);

        status = new TextView(this);
        status.setTextSize(14);
        status.setTextColor(android.graphics.Color.rgb(55, 48, 62));
        status.setPadding(0, dp(14), 0, dp(8));
        status.setGravity(Gravity.START);
        status.setText("Captura desligada. Nenhuma coordenada está sendo lida.");
        root.addView(status);

        setContentView(scroll);
    }

    private void requestCaptureStart() {
        if (!Shizuku.pingBinder()) {
            setStatus(Build.VERSION.SDK_INT >= 30
                    ? "Shizuku não está conectado. Ative a Depuração sem fio, inicie/pareie Shizuku e tente novamente."
                    : "Shizuku não está conectado. No Android 10, inicie-o via ADB com um computador/USB e tente novamente.");
            return;
        }

        try {
            int serverVersion = Shizuku.getVersion();
            if (serverVersion < 13) {
                setStatus("Atualize o Shizuku para a versão 13 ou superior para usar este leitor ADB.");
                return;
            }
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                setStatus("Aguardando autorização do Shizuku para ler eventos de toque…");
                Shizuku.requestPermission(REQUEST_SHIZUKU_PERMISSION);
                return;
            }
            bindAndStartCapture();
        } catch (RuntimeException error) {
            setStatus("Não foi possível consultar o Shizuku: " + error.getMessage());
        }
    }

    private void bindAndStartCapture() {
        if (!Shizuku.pingBinder()) {
            setStatus("O Shizuku desconectou antes de iniciar a captura.");
            return;
        }
        startRequested = true;
        if (touchService != null) {
            startRemoteCapture();
            return;
        }
        if (bindRequested) {
            setStatus("Conexão ADB já está sendo iniciada…");
            return;
        }
        try {
            setStatus("Iniciando o processo ADB que vai identificar a tela de toque…");
            Shizuku.bindUserService(userServiceArgs, serviceConnection);
            bindRequested = true;
        } catch (RuntimeException error) {
            bindRequested = false;
            startRequested = false;
            setStatus("Falha ao iniciar o serviço ADB do Shizuku: " + error.getMessage());
        }
    }

    private void startRemoteCapture() {
        if (touchService == null) {
            setStatus("Aguardando o serviço ADB…");
            return;
        }
        try {
            int rotation = getWindowManager().getDefaultDisplay().getRotation();
            touchService.startCapture(touchCallback, rotation);
            setStatus("Pedido enviado. Procurando o digitalizador e aguardando eventos de toque…");
        } catch (Exception error) {
            startRequested = false;
            setStatus("Não foi possível iniciar getevent: " + error.getMessage());
        }
    }

    private void stopCapture() {
        startRequested = false;
        if (touchService != null) {
            try { touchService.stopCapture(); } catch (Exception ignored) { }
        }
        if (bindRequested && Shizuku.pingBinder()) {
            try {
                Shizuku.unbindUserService(userServiceArgs, serviceConnection, true);
            } catch (RuntimeException error) {
                setStatus("Captura parada; não foi possível encerrar o processo ADB: " + error.getMessage());
            }
        }
        touchService = null;
        bindRequested = false;
        setStatus("Captura desligada. Nenhuma coordenada está sendo lida.");
    }

    private void refreshConnectionStatus() {
        if (Shizuku.pingBinder()) {
            setStatus("Shizuku está conectado. A captura permanece desligada até você iniciá-la.");
        } else if (Build.VERSION.SDK_INT >= 30) {
            setStatus("Shizuku ainda não está conectado. Ative a Depuração sem fio e inicie Shizuku.");
        } else {
            setStatus("Shizuku ainda não está conectado. No Android 10, inicie-o via ADB por computador/USB.");
        }
    }

    private void openShizuku() {
        try {
            Intent launch = getPackageManager().getLaunchIntentForPackage(SHIZUKU_PACKAGE);
            if (launch != null) {
                startActivity(launch);
            } else {
                startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://shizuku.rikka.app/download/")));
            }
        } catch (Exception error) {
            setStatus("Não foi possível abrir Shizuku: " + error.getMessage());
        }
    }

    private Button button(String text) {
        Button button = new Button(this);
        button.setText(text);
        button.setAllCaps(false);
        return button;
    }

    private void addNote(LinearLayout root, String message) {
        TextView note = new TextView(this);
        note.setText(message);
        note.setTextSize(13);
        note.setTextColor(android.graphics.Color.DKGRAY);
        note.setPadding(0, dp(10), 0, dp(10));
        root.addView(note);
    }

    private void setStatus(String message) {
        if (status != null) status.setText(message);
    }

    @Override
    protected void onDestroy() {
        startRequested = false;
        if (touchService != null) {
            try { touchService.stopCapture(); } catch (Exception ignored) { }
        }
        if (bindRequested && Shizuku.pingBinder()) {
            try { Shizuku.unbindUserService(userServiceArgs, serviceConnection, true); }
            catch (RuntimeException ignored) { }
        }
        touchService = null;
        bindRequested = false;
        Shizuku.removeBinderReceivedListener(binderReceivedListener);
        Shizuku.removeBinderDeadListener(binderDeadListener);
        Shizuku.removeRequestPermissionResultListener(permissionResultListener);
        super.onDestroy();
    }

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}
