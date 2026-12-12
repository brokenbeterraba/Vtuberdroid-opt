package com.brokenbeterraba.vtuberdroidopt;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

public final class MainActivity extends Activity {
    private static final int REQ_STORAGE = 10;
    private static final int REQ_CAMERA = 11;
    private static final int REQ_MIC = 12;
    private static final int REQ_OVERLAY = 13;
    private static final String ROOT_PATH = "/storage/emulated/0/vtuberdroid";

    private TextView status;
    private LinearLayout modelList;
    private Switch cameraSwitch;
    private Switch micSwitch;
    private Switch touchSwitch;
    private String selectedModelPath;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        buildNativeUi();
        refreshModels();
    }

    private void buildNativeUi() {
        int pad = dp(16);
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);
        root.setBackgroundColor(Color.rgb(248, 247, 250));
        scroll.addView(root);

        TextView title = new TextView(this);
        title.setText("VtuberDroid Opt");
        title.setTextSize(24);
        title.setTextColor(Color.rgb(38, 31, 46));
        root.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("Overlay leve • controles nativos • protótipo");
        subtitle.setTextSize(13);
        subtitle.setTextColor(Color.DKGRAY);
        root.addView(subtitle);

        Button start = button("Iniciar personagem flutuante");
        start.setOnClickListener(v -> startOverlay());
        root.addView(start);

        Button stop = button("Parar overlay e captura");
        stop.setOnClickListener(v -> sendService(OverlayService.ACTION_STOP));
        root.addView(stop);

        cameraSwitch = new Switch(this);
        cameraSwitch.setText("Câmera frontal (captura econômica)");
        cameraSwitch.setTextColor(Color.BLACK);
        cameraSwitch.setOnCheckedChangeListener((b, checked) -> {
            if (checked && checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                cameraSwitch.setChecked(false);
                requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
                return;
            }
            sendBoolean(OverlayService.ACTION_CAMERA, checked);
        });
        root.addView(cameraSwitch);

        micSwitch = new Switch(this);
        micSwitch.setText("Microfone (movimento de fala)");
        micSwitch.setTextColor(Color.BLACK);
        micSwitch.setOnCheckedChangeListener((b, checked) -> {
            if (checked && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                micSwitch.setChecked(false);
                requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
                return;
            }
            sendBoolean(OverlayService.ACTION_MIC, checked);
        });
        root.addView(micSwitch);

        touchSwitch = new Switch(this);
        touchSwitch.setText("Ignorar toques (pass-through)");
        touchSwitch.setTextColor(Color.BLACK);
        touchSwitch.setOnCheckedChangeListener((b, checked) ->
                sendBoolean(OverlayService.ACTION_TOUCH, checked));
        root.addView(touchSwitch);

        TextView scaleLabel = new TextView(this);
        scaleLabel.setText("Escala do personagem: 100%");
        scaleLabel.setTextColor(Color.DKGRAY);
        root.addView(scaleLabel);

        SeekBar scale = new SeekBar(this);
        scale.setMax(150);
        scale.setProgress(50);
        scale.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                int percent = 50 + progress;
                scaleLabel.setText("Escala do personagem: " + percent + "%");
                Intent i = new Intent(MainActivity.this, OverlayService.class);
                i.setAction(OverlayService.ACTION_SCALE);
                i.putExtra(OverlayService.EXTRA_SCALE, percent / 100.0f);
                startServiceCompat(i);
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { }
        });
        root.addView(scale);

        Button storage = button("Abrir pasta / permissões");
        storage.setOnClickListener(v -> ensureStorageAccess());
        root.addView(storage);

        Button reload = button("Procurar modelos em /vtuberdroid");
        reload.setOnClickListener(v -> refreshModels());
        root.addView(reload);

        status = new TextView(this);
        status.setTextColor(Color.rgb(55, 48, 62));
        status.setTextSize(13);
        status.setPadding(0, dp(10), 0, dp(10));
        root.addView(status);

        TextView modelsTitle = new TextView(this);
        modelsTitle.setText("Modelos encontrados");
        modelsTitle.setTextSize(18);
        modelsTitle.setTextColor(Color.rgb(38, 31, 46));
        root.addView(modelsTitle);

        modelList = new LinearLayout(this);
        modelList.setOrientation(LinearLayout.VERTICAL);
        root.addView(modelList);

        TextView foot = new TextView(this);
        foot.setText("Nesta primeira build, PNG pode ser exibido no overlay. Arquivos .model3.json são detectados, mas o renderizador Cubism ainda será integrado.");
        foot.setTextSize(12);
        foot.setTextColor(Color.DKGRAY);
        foot.setPadding(0, dp(16), 0, dp(8));
        root.addView(foot);

        setContentView(scroll);
    }

    private Button button(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        return b;
    }

    private void startOverlay() {
        if (!Settings.canDrawOverlays(this)) {
            Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            startActivityForResult(i, REQ_OVERLAY);
            status.setText("Permita exibir sobre outros apps e toque em iniciar novamente.");
            return;
        }
        if (!hasStoragePermission()) {
            ensureStorageAccess();
            return;
        }
        File root = new File(ROOT_PATH);
        if (!root.exists()) root.mkdirs();
        Intent i = new Intent(this, OverlayService.class);
        i.setAction(OverlayService.ACTION_START);
        i.putExtra(OverlayService.EXTRA_MODEL, selectedModelPath);
        startServiceCompat(i);
        status.setText("Overlay solicitado. PNG: imagem; Live2D: detectado, motor pendente.");
    }

    private void sendBoolean(String action, boolean value) {
        Intent i = new Intent(this, OverlayService.class);
        i.setAction(action);
        i.putExtra(OverlayService.EXTRA_ENABLED, value);
        startServiceCompat(i);
    }

    private void sendService(String action) {
        Intent i = new Intent(this, OverlayService.class);
        i.setAction(action);
        startServiceCompat(i);
    }

    private void startServiceCompat(Intent i) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(i);
        else startService(i);
    }

    private boolean hasStoragePermission() {
        if (Build.VERSION.SDK_INT >= 23) {
            return checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
                    && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
        }
        return true;
    }

    private void ensureStorageAccess() {
        if (Build.VERSION.SDK_INT >= 23 && !hasStoragePermission()) {
            requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_STORAGE);
        } else {
            File dir = new File(ROOT_PATH);
            if (!dir.exists()) dir.mkdirs();
            refreshModels();
        }
    }

    private void refreshModels() {
        modelList.removeAllViews();
        if (!hasStoragePermission()) {
            status.setText("Conceda acesso ao armazenamento para ler /storage/emulated/0/vtuberdroid.");
            Button grant = button("Conceder acesso ao armazenamento");
            grant.setOnClickListener(v -> ensureStorageAccess());
            modelList.addView(grant);
            return;
        }

        File root = new File(ROOT_PATH);
        if (!root.exists()) root.mkdirs();
        List<File> found = new ArrayList<>();
        scan(root, found, 0);
        Collections.sort(found, Comparator.comparing(f ->
                f.getName().toLowerCase().endsWith(".model3.json") ? "0" + f.getName() : "1" + f.getName()));

        if (found.isEmpty()) {
            status.setText("Pasta: " + ROOT_PATH + "\nNenhum PNG ou .model3.json encontrado.");
            return;
        }

        status.setText("Pasta: " + ROOT_PATH + "\nEncontrados: " + found.size());
        for (File f : found) {
            boolean isPng = f.getName().toLowerCase().endsWith(".png");
            Button item = button(f.getName() + (isPng
                    ? "  • imagem de avatar" : "  • modelo Live2D detectado"));
            item.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            item.setOnClickListener(v -> {
                selectedModelPath = f.getAbsolutePath();
                if (isPng) {
                    sendModel(selectedModelPath);
                    Toast.makeText(this, "Imagem selecionada para o overlay", Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(this, "Modelo detectado. O motor Cubism ainda não está ligado nesta build.", Toast.LENGTH_LONG).show();
                }
            });
            modelList.addView(item);
        }
    }

    private void sendModel(String path) {
        Intent i = new Intent(this, OverlayService.class);
        i.setAction(OverlayService.ACTION_MODEL);
        i.putExtra(OverlayService.EXTRA_MODEL, path);
        startServiceCompat(i);
    }

    private void scan(File dir, List<File> out, int depth) {
        if (depth > 5 || out.size() >= 300 || dir == null || !dir.isDirectory()) return;
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File child : children) {
            if (out.size() >= 300) return;
            if (child.isDirectory() && !child.isHidden()) {
                scan(child, out, depth + 1);
            } else if (child.isFile()) {
                String n = child.getName().toLowerCase();
                if (n.endsWith(".png") || n.endsWith(".model3.json")) out.add(child);
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_OVERLAY) {
            status.setText(Settings.canDrawOverlays(this)
                    ? "Permissão de overlay concedida. Toque em iniciar."
                    : "A permissão de overlay ainda não foi concedida.");
        }
        if (requestCode == REQ_STORAGE) refreshModels();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        boolean granted = results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED;
        if (requestCode == REQ_STORAGE) refreshModels();
        if (requestCode == REQ_CAMERA && granted) cameraSwitch.setChecked(true);
        if (requestCode == REQ_MIC && granted) micSwitch.setChecked(true);
    }

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}
