package com.brokenbeterraba.vtuberdroidopt;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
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
    private static final int MAX_MODELS = 200;
    private static final int MAX_SCAN_DEPTH = 7;

    private TextView status;
    private LinearLayout modelList;
    private Switch cameraSwitch;
    private Switch micSwitch;
    private Switch touchSwitch;
    private Switch touchGazeSwitch;
    private String selectedModelPath;
    private android.content.BroadcastReceiver cameraStatusReceiver;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        VtuberLog.initialize(this);
        VtuberLog.i("MainActivity", "Application started; Android API="
                + Build.VERSION.SDK_INT + ", device=" + Build.MANUFACTURER + " " + Build.MODEL);
        VtuberLog.captureLogcatAsync("previous-session-startup");
        buildNativeUi();
        cameraStatusReceiver = new android.content.BroadcastReceiver() {
            @Override public void onReceive(android.content.Context context, Intent intent) {
                if (status == null) return;
                String state = intent.getStringExtra("state");
                String detail = intent.getStringExtra("detail");
                status.setText("Câmera: " + (state == null ? "—" : state) + "\n"
                        + (detail == null ? "Sem detalhes" : detail));
            }
        };
        registerReceiver(cameraStatusReceiver,
                new android.content.IntentFilter("com.brokenbeterraba.vtuberdroidopt.CAMERA_STATUS"));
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
        subtitle.setText("Live2D nativo • overlay transparente • baixo consumo");
        subtitle.setTextSize(13);
        subtitle.setTextColor(Color.DKGRAY);
        root.addView(subtitle);

        Button advanced = button("Configurações avançadas • câmera, texturas e rastreamento");
        advanced.setOnClickListener(v ->
                startActivity(new Intent(this, AdvancedSettingsActivity.class)));
        root.addView(advanced);

        Button start = button("Iniciar personagem flutuante");
        start.setOnClickListener(v -> startOverlay());
        root.addView(start);

        Button stop = button("Parar overlay e captura");
        stop.setOnClickListener(v -> sendService(OverlayService.ACTION_STOP));
        root.addView(stop);

        cameraSwitch = new Switch(this);
        cameraSwitch.setText("Ativar / reiniciar FaceTrack — rosto neutro por 1 segundo ao ligar");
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

        Button restartCamera = button("Reiniciar câmera agora");
        restartCamera.setOnClickListener(v -> {
            if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
                return;
            }
            sendBoolean(OverlayService.ACTION_CAMERA, true);
            if (status != null) status.setText("Câmera: REINICIANDO\\nEncerrando a sessão anterior e abrindo uma nova…");
        });
        root.addView(restartCamera);

        micSwitch = new Switch(this);
        micSwitch.setText("Microfone (lip sync por volume)");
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

        android.content.SharedPreferences touchPreferences =
                getSharedPreferences("vtuberdroid_touch", MODE_PRIVATE);
        touchGazeSwitch = new Switch(this);
        touchGazeSwitch.setText("Olhar acompanha onde toco na tela (opcional / ADB)");
        touchGazeSwitch.setTextColor(Color.BLACK);
        touchGazeSwitch.setChecked(touchPreferences.getBoolean("gaze_enabled", false));
        touchGazeSwitch.setOnCheckedChangeListener((b, checked) -> {
            touchPreferences.edit().putBoolean("gaze_enabled", checked).apply();
            Intent gazeIntent = new Intent(OverlayService.ACTION_TOUCH_GAZE_ENABLED);
            gazeIntent.setPackage(getPackageName());
            gazeIntent.putExtra(OverlayService.EXTRA_ENABLED, checked);
            sendBroadcast(gazeIntent);
            Toast.makeText(this, checked
                    ? "Olhar por toque ativado. Configure a Depuração ADB opcional."
                    : "Olhar por toque desativado.", Toast.LENGTH_SHORT).show();
        });
        root.addView(touchGazeSwitch);

        Button touchDebug = button("Configurar Depuração Wi-Fi / olhar por toque");
        touchDebug.setOnClickListener(v ->
                startActivity(new Intent(this, TouchDebugActivity.class)));
        root.addView(touchDebug);
        TextView touchNote = new TextView(this);
        touchNote.setText("A captura é opcional e só começa quando você solicitar na tela de depuração. Android 11 ou superior: use Depuração sem fio com Shizuku. Android 10: exige iniciar Shizuku por ADB via computador/USB.");
        touchNote.setTextSize(12);
        touchNote.setTextColor(Color.DKGRAY);
        root.addView(touchNote);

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

        Button exportLogs = button("Salvar diagnóstico / logs");
        exportLogs.setOnClickListener(v -> {
            VtuberLog.i("MainActivity", "User requested diagnostic export");
            VtuberLog.captureLogcatAsync("manual-export");
            Toast.makeText(this, "Logs em: " + VtuberLog.getLogDirectoryPath(),
                    Toast.LENGTH_LONG).show();
        });
        root.addView(exportLogs);

        status = new TextView(this);
        status.setTextColor(Color.rgb(55, 48, 62));
        status.setTextSize(13);
        status.setPadding(0, dp(10), 0, dp(10));
        root.addView(status);

        TextView modelsTitle = new TextView(this);
        modelsTitle.setText("Modelos Live2D");
        modelsTitle.setTextSize(18);
        modelsTitle.setTextColor(Color.rgb(38, 31, 46));
        root.addView(modelsTitle);

        modelList = new LinearLayout(this);
        modelList.setOrientation(LinearLayout.VERTICAL);
        root.addView(modelList);

        TextView foot = new TextView(this);
        foot.setText("Cada entrada representa um arquivo .model3.json. Texturas, motions, expressions e physics pertencem ao modelo e não aparecem como personagens separados.");
        foot.setTextSize(12);
        foot.setTextColor(Color.DKGRAY);
        foot.setPadding(0, dp(16), 0, dp(8));
        root.addView(foot);

        setContentView(scroll);
    }

    @Override protected void onDestroy() {
        if (cameraStatusReceiver != null) {
            try { unregisterReceiver(cameraStatusReceiver); } catch (RuntimeException ignored) { }
            cameraStatusReceiver = null;
        }
        super.onDestroy();
    }

    private Button button(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        return b;
    }

    private void startOverlay() {
        if (selectedModelPath == null || selectedModelPath.isEmpty()) {
            Toast.makeText(this, "Selecione um modelo Live2D primeiro.", Toast.LENGTH_SHORT).show();
            return;
        }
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
        Intent i = new Intent(this, OverlayService.class);
        i.setAction(OverlayService.ACTION_START);
        i.putExtra(OverlayService.EXTRA_MODEL, selectedModelPath);
        startServiceCompat(i);
        status.setText("Inicializando modelo: " + new File(selectedModelPath).getName());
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
        VtuberLog.i("ModelScanner", "Scanning model root: " + root.getAbsolutePath());
        List<File> found = new ArrayList<>();
        scanForModels(root, found, 0);
        Collections.sort(found, Comparator.comparing(this::modelDisplayName,
                String.CASE_INSENSITIVE_ORDER));

        if (found.isEmpty()) {
            selectedModelPath = null;
            status.setText("Pasta: " + ROOT_PATH + "\nNenhum arquivo .model3.json encontrado.");
            return;
        }

        status.setText("Pasta: " + ROOT_PATH + "\nModelos encontrados: " + found.size()
                + (found.size() >= MAX_MODELS ? " (limite de segurança)" : ""));
        for (File modelFile : found) {
            String displayName = modelDisplayName(modelFile);
            String relative = relativePath(root, modelFile.getParentFile());
            String label = relative.isEmpty() || relative.equals(displayName)
                    ? displayName : displayName + "  •  " + relative;
            Button item = button(label);
            item.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            item.setOnClickListener(v -> {
                selectedModelPath = modelFile.getAbsolutePath();
                status.setText("Selecionado: " + label + "\nToque em Iniciar personagem flutuante.");
                for (int i = 0; i < modelList.getChildCount(); i++) {
                    modelList.getChildAt(i).setAlpha(modelList.getChildAt(i) == item ? 1.0f : 0.78f);
                }
            });
            modelList.addView(item);
        }
    }

    /**
     * A directory containing one or more model3 entry points is a model
     * package. Add only those entry points and do not descend into its
     * textures/motions/physics folders, so texture PNG files are never
     * presented as standalone avatars.
     */
    private void scanForModels(File directory, List<File> out, int depth) {
        if (directory == null || depth > MAX_SCAN_DEPTH || out.size() >= MAX_MODELS
                || !directory.isDirectory() || directory.isHidden()) return;

        File[] children = directory.listFiles();
        if (children == null) return;
        List<File> modelFiles = new ArrayList<>();
        List<File> childDirectories = new ArrayList<>();

        for (File child : children) {
            if (child.isFile() && child.getName().toLowerCase().endsWith(".model3.json")) {
                modelFiles.add(child);
            } else if (child.isDirectory() && !child.isHidden() && !isAssetDirectory(child.getName())) {
                childDirectories.add(child);
            }
        }

        if (!modelFiles.isEmpty()) {
            for (File modelFile : modelFiles) {
                if (out.size() >= MAX_MODELS) break;
                out.add(modelFile);
            }
            return;
        }

        Collections.sort(childDirectories, Comparator.comparing(File::getName,
                String.CASE_INSENSITIVE_ORDER));
        for (File childDirectory : childDirectories) {
            if (out.size() >= MAX_MODELS) return;
            scanForModels(childDirectory, out, depth + 1);
        }
    }

    private boolean isAssetDirectory(String name) {
        String value = name.toLowerCase();
        return value.equals("textures") || value.equals("texture")
                || value.equals("motions") || value.equals("motion")
                || value.equals("expressions") || value.equals("expression")
                || value.equals("physics") || value.equals("pose")
                || value.equals("sounds") || value.equals("sound")
                || value.equals("cache") || value.equals("thumbnail")
                || value.equals("thumbnails");
    }

    private String modelDisplayName(File modelFile) {
        String name = modelFile.getName();
        String suffix = ".model3.json";
        if (name.toLowerCase().endsWith(suffix)) {
            name = name.substring(0, name.length() - suffix.length());
        }
        if (name.equalsIgnoreCase("model3") || name.isEmpty()) {
            File parent = modelFile.getParentFile();
            if (parent != null) return parent.getName();
        }
        return name;
    }

    private String relativePath(File root, File directory) {
        if (directory == null) return "";
        String rootPath = root.getAbsolutePath();
        String directoryPath = directory.getAbsolutePath();
        if (directoryPath.equals(rootPath)) return "";
        if (directoryPath.startsWith(rootPath + File.separator)) {
            return directoryPath.substring(rootPath.length() + 1);
        }
        return directory.getName();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_OVERLAY) {
            status.setText(Settings.canDrawOverlays(this)
                    ? "Permissão de overlay concedida. Toque em iniciar."
                    : "A permissão de overlay ainda não foi concedida.");
        }
        if (requestCode == REQ_STORAGE) {
            VtuberLog.initialize(this);
            VtuberLog.i("MainActivity", "Storage permission result returned");
            refreshModels();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        boolean granted = results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED;
        if (requestCode == REQ_STORAGE) {
            VtuberLog.initialize(this);
            VtuberLog.i("MainActivity", "Storage permission granted=" + granted);
            refreshModels();
        }
        if (requestCode == REQ_CAMERA && granted) cameraSwitch.setChecked(true);
        if (requestCode == REQ_MIC && granted) micSwitch.setChecked(true);
    }

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}
