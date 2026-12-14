package com.brokenbeterraba.vtuberdroidopt;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import rikka.shizuku.Shizuku;

/**
 * Configuration UI only. The long-running ADB reader is owned by OverlayService,
 * never by this Activity, so leaving this screen does not interrupt touch gaze.
 */
public final class TouchDebugActivity extends Activity {
    private static final int REQUEST_SHIZUKU_PERMISSION = 701;
    private static final String SHIZUKU_PACKAGE = "moe.shizuku.privileged.api";
    private TextView status;
    private boolean startRequested;
    private BroadcastReceiver statusReceiver;

    private final Shizuku.OnBinderReceivedListener binderReceivedListener =
            () -> runOnUiThread(() -> setStatus("Shizuku conectado. Você já pode iniciar a captura."));
    private final Shizuku.OnBinderDeadListener binderDeadListener =
            () -> runOnUiThread(() -> setStatus(
                    "A conexão com Shizuku foi perdida. Reinicie Shizuku para retomar o rastreamento."));
    private final Shizuku.OnRequestPermissionResultListener permissionResultListener =
            (requestCode, grantResult) -> {
                if (requestCode != REQUEST_SHIZUKU_PERMISSION) return;
                if (grantResult == PackageManager.PERMISSION_GRANTED) {
                    setStatus("Permissão concedida. Enviando a captura ao serviço persistente…");
                    sendCaptureStart();
                } else {
                    startRequested = false;
                    setStatus("Permissão do Shizuku negada. A captura permanece desligada.");
                }
            };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
        Shizuku.addBinderReceivedListenerSticky(binderReceivedListener);
        Shizuku.addBinderDeadListener(binderDeadListener);
        Shizuku.addRequestPermissionResultListener(permissionResultListener);

        statusReceiver = new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                String state = intent.getStringExtra("state");
                String detail = intent.getStringExtra("detail");
                setStatus((state == null ? "ADB" : state) + "\n"
                        + (detail == null ? "Sem detalhes" : detail));
            }
        };
        IntentFilter filter = new IntentFilter("com.brokenbeterraba.vtuberdroidopt.TOUCH_STATUS");
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(statusReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(statusReceiver, filter);
        }
        refreshConnectionStatus();
        Intent query = new Intent(this, OverlayService.class);
        query.setAction(OverlayService.ACTION_TOUCH_CAPTURE_STATUS);
        startServiceCompat(query);
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (startRequested) {
            Intent update = new Intent(this, OverlayService.class);
            update.setAction(OverlayService.ACTION_TOUCH_CAPTURE_ROTATION);
            startServiceCompat(update);
            setStatus("Orientação alterada. Atualizando a conversão das coordenadas…");
        }
    }

    private void buildUi() {
        int pad = dp(16);
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);
        root.setBackgroundColor(ThemeHelper.background(this));
        scroll.addView(root);

        TextView title = new TextView(this);
        title.setText(AppSettings.text(this, "Depuração Wi-Fi • olhar por toque"));
        title.setTextSize(22);
        title.setTextColor(ThemeHelper.primaryText(this));
        root.addView(title);

        addNote(root, "Recurso opcional. O leitor ADB é mantido pelo OverlayService, não por esta tela. Depois de iniciar, você pode voltar ao menu ou abrir outro aplicativo sem perder o rastreamento, desde que a sobreposição continue ativa.");
        if (Build.VERSION.SDK_INT >= 30) {
            addNote(root, "Android 11 ou superior: ative Opções do desenvolvedor → Depuração sem fio. Abra Shizuku, faça o pareamento com o código mostrado pelo Android e retorne aqui.");
        } else {
            addNote(root, "Android 10: use ADB por computador/USB (ou outro método suportado pelo Shizuku) para iniciar o servidor. Depois retorne aqui.");
        }
        addNote(root, "Privacidade: enquanto a captura estiver ativa, posições de toque em outros aplicativos e teclados também podem ser observadas. Não digite senhas, PINs ou dados sensíveis durante a captura. As coordenadas não são gravadas; use Parar captura para encerrar o leitor.");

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

        Button stop = button("Parar captura ADB");
        stop.setOnClickListener(v -> stopCapture());
        root.addView(stop);

        status = new TextView(this);
        status.setTextSize(14);
        status.setTextColor(ThemeHelper.secondaryText(this));
        status.setPadding(0, dp(14), 0, dp(8));
        status.setGravity(Gravity.START);
        status.setText(AppSettings.text(this, "Captura desligada. Nenhuma coordenada está sendo lida."));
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
            if (Shizuku.getVersion() < 13) {
                setStatus("Atualize o Shizuku para a versão 13 ou superior para usar este leitor ADB.");
                return;
            }
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                setStatus("Aguardando autorização do Shizuku para ler eventos de toque…");
                Shizuku.requestPermission(REQUEST_SHIZUKU_PERMISSION);
                return;
            }
            sendCaptureStart();
        } catch (RuntimeException error) {
            setStatus("Não foi possível consultar o Shizuku: " + error.getMessage());
        }
    }

    private void sendCaptureStart() {
        startRequested = true;
        Intent start = new Intent(this, OverlayService.class);
        start.setAction(OverlayService.ACTION_TOUCH_CAPTURE_START);
        startServiceCompat(start);
        setStatus("Pedido enviado ao serviço persistente. A captura continuará mesmo se você sair desta tela.");
    }

    private void stopCapture() {
        startRequested = false;
        Intent stop = new Intent(this, OverlayService.class);
        stop.setAction(OverlayService.ACTION_TOUCH_CAPTURE_STOP);
        startServiceCompat(stop);
        setStatus("Solicitando encerramento do leitor ADB…");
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
            if (launch != null) startActivity(launch);
            else startActivity(new Intent(Intent.ACTION_VIEW,
                    Uri.parse("https://shizuku.rikka.app/download/")));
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
        note.setTextColor(ThemeHelper.secondaryText(this));
        note.setPadding(0, dp(10), 0, dp(10));
        root.addView(note);
    }

    private void setStatus(String message) {
        if (status != null) status.setText(message);
    }

    private void startServiceCompat(Intent intent) {
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent);
        else startService(intent);
    }

    @Override
    protected void onDestroy() {
        if (statusReceiver != null) {
            try { unregisterReceiver(statusReceiver); } catch (RuntimeException ignored) { }
            statusReceiver = null;
        }
        Shizuku.removeBinderReceivedListener(binderReceivedListener);
        Shizuku.removeBinderDeadListener(binderDeadListener);
        Shizuku.removeRequestPermissionResultListener(permissionResultListener);
        // Deliberately do NOT stop/unbind the touch reader here. OverlayService owns it.
        super.onDestroy();
    }

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}
