package com.brokenbeterraba.vtuberdroidopt;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.os.Build;
import org.json.JSONObject;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.Locale;

public final class AppSettings {
    private static final String PREFS = "vtuberdroid_advanced";
    public static final String CAMERA_FACING = "camera_facing";
    public static final String APP_THEME = "app_theme";
    public static final String CAMERA_SIZE = "camera_size";
    public static final String CAMERA_FPS = "camera_fps";
    public static final String RENDER_FPS = "render_fps";
    public static final String PHYSICS_FPS = "physics_fps";
    public static final String TEXTURE_SIDE = "texture_side";
    public static final String TEXTURE_BUDGET = "texture_budget";
    public static final String SENSITIVITY_HEAD = "sensitivity_head";
    public static final String SENSITIVITY_PITCH = "sensitivity_pitch";
    public static final String SENSITIVITY_BLINK = "sensitivity_blink";
    public static final String SENSITIVITY_MOUTH = "sensitivity_mouth";
    public static final String SENSITIVITY_GAZE = "sensitivity_gaze";
    public static final String SENSITIVITY_EXPRESSION = "sensitivity_expression";
    public static final String SMOOTHING = "smoothing";
    public static final String RECENTER_PROFILE = "recenter_profile";
    public static final String AUTO_RECENTER_LOST = "auto_recenter_lost";
    public static final String HEAD_ROLL_ENABLED = "head_roll_enabled";
    public static final String LINK_BLINK_WHEN_TURNED = "link_blink_when_turned";
    public static final String BLINK_LINK_ANGLE = "blink_link_angle";
    public static final String CAMERA_ENABLED = "camera_enabled";
    public static final String MIC_ENABLED = "mic_enabled";
    public static final String MIC_LIPSYNC_SENSITIVITY = "mic_lipsync_sensitivity";
    public static final String MIC_NOISE_GATE = "mic_noise_gate";
    public static final String FACE_DETECTION_CONFIDENCE = "face_detection_confidence";
    public static final String FACE_PRESENCE_CONFIDENCE = "face_presence_confidence";
    public static final String FACE_TRACKING_CONFIDENCE = "face_tracking_confidence";

    public static final String APP_LANGUAGE = "app_language";
    public static final String TRACKING_PROFILE = "tracking_profile";
    public static final String MAX_EYE_OPEN = "max_eye_open";
    public static final String MAX_TRACKING_LANDMARKS = "max_tracking_landmarks";
    private static boolean configLoaded;
    private static boolean writingConfig;
    private static SharedPreferences.OnSharedPreferenceChangeListener configListener;
    private AppSettings() { }
    private static synchronized void initializeConfig(Context context) {
        if (configLoaded) return;
        Context app = context.getApplicationContext();
        SharedPreferences p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        File dir = new File(app.getFilesDir(), "config");
        File file = new File(dir, "settings.json");
        if (file.isFile()) try (FileInputStream in = new FileInputStream(file)) {
            byte[] bytes = new byte[(int)Math.min(file.length(), 1048576)];
            int n = in.read(bytes);
            if (n > 0) {
                JSONObject json = new JSONObject(new String(bytes, 0, n, "UTF-8"));
                SharedPreferences.Editor e = p.edit();
                java.util.Iterator<String> it = json.keys();
                while (it.hasNext()) {
                    String k = it.next(); Object v = json.opt(k);
                    if (v instanceof Boolean) e.putBoolean(k, (Boolean)v);
                    else if (v instanceof Number) e.putInt(k, ((Number)v).intValue());
                    else if (v instanceof String) e.putString(k, (String)v);
                }
                writingConfig = true; e.commit(); writingConfig = false;
            }
        } catch (Throwable error) { android.util.Log.w("AppSettings", "Config load failed", error); }
        configListener = (shared, key) -> saveConfig(app, shared);
        p.registerOnSharedPreferenceChangeListener(configListener);
        configLoaded = true;
        saveConfig(app, p);
    }
    private static synchronized void saveConfig(Context context, SharedPreferences p) {
        if (writingConfig) return;
        try {
            File dir = new File(context.getFilesDir(), "config");
            if (!dir.exists() && !dir.mkdirs()) return;
            JSONObject json = new JSONObject();
            for (java.util.Map.Entry<String, ?> entry : p.getAll().entrySet()) {
                Object v = entry.getValue();
                if (v instanceof String || v instanceof Boolean || v instanceof Number) json.put(entry.getKey(), v);
            }
            File tmp = new File(dir, "settings.json.tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(json.toString(2).getBytes("UTF-8")); out.getFD().sync();
            }
            File target = new File(dir, "settings.json");
            if (!tmp.renameTo(target)) {
                try (FileInputStream in = new FileInputStream(tmp); FileOutputStream out = new FileOutputStream(target)) {
                    byte[] b = new byte[8192]; int n; while ((n=in.read(b))>0) out.write(b,0,n); out.getFD().sync();
                }
                tmp.delete();
            }
        } catch (Throwable error) { android.util.Log.w("AppSettings", "Config save failed", error); }
    }
    public static Context localizedContext(Context base) {
        String selected = string(base, APP_LANGUAGE, "system");
        Locale locale = "system".equals(selected)
                ? (Build.VERSION.SDK_INT >= 24 ? base.getResources().getConfiguration().getLocales().get(0)
                    : base.getResources().getConfiguration().locale)
                : Locale.forLanguageTag(selected);
        Configuration config = new Configuration(base.getResources().getConfiguration());
        config.setLocale(locale);
        return base.createConfigurationContext(config);
    }
    public static String language(Context context) {
        String selected = string(context, APP_LANGUAGE, "system");
        if (!"system".equals(selected)) return selected;

        Locale locale = Build.VERSION.SDK_INT >= 24
                ? context.getResources().getConfiguration().getLocales().get(0)
                : context.getResources().getConfiguration().locale;
        if (locale == null) return "pt";

        String language = locale.getLanguage();
        if ("pt".equals(language) || "en".equals(language)
                || "es".equals(language) || "fr".equals(language)) return language;

        // Use the country from Android's locale only; this does not request GPS/location access.
        String country = locale.getCountry().toUpperCase(Locale.ROOT);
        if (java.util.Arrays.asList("BR","PT","AO","MZ","CV","GW","ST","TL","GQ").contains(country)) return "pt";
        if (java.util.Arrays.asList("ES","MX","AR","BO","CL","CO","CR","CU","DO","EC","SV","GT","HN","NI","PA","PY","PE","PR","UY","VE").contains(country)) return "es";
        if (java.util.Arrays.asList("FR","SN","CI","CM","CD","CG","GA","ML","NE","BF","TG","BJ","GN","MG","DJ","HT","RW","BI","CF","TD","KM").contains(country)) return "fr";
        return "en";
    }

    public static String text(Context context, String source) {
        String lang = language(context);
        if ("pt".equals(lang) || source == null) return source;
        String[] pt = {
            "Principal","Avançada","Iniciar personagem flutuante","Parar overlay e rastreamento",
            "Câmera / FaceTrack — reinicia e verifica a sessão","Calibrar FaceTrack agora (olhar neutro por 1 segundo)",
            "Reiniciar câmera agora","Microfone (lip sync por volume)","Ignorar toques (pass-through)",
            "Olhar acompanha onde toco na tela (opcional / ADB)","Configurar Depuração Wi-Fi / olhar por toque",
            "Abrir pasta / permissões","Procurar modelos em /vtuberdroid","Selecionar arquivo JSON do modelo (.model3.json)",
            "Diagnóstico visual FaceTrack (câmera + pontos)","Configurações avançadas","Tema do aplicativo",
            "Câmera","Resolução da câmera","FPS da câmera","FPS do renderizador Live2D","FPS da física Live2D",
            "Idioma do aplicativo","Automático (idioma do sistema)","Português","Salvar configurações",
            "Sensibilidade do rastreamento facial","Movimento da cabeça (esquerda/direita)",
            "Inclinação da cabeça (cima/baixo)","Piscar dos olhos","Abertura da boca","Direção do olhar",
            "Expressões (sobrancelhas, sorriso e olhos)","Suavização do movimento","Recalibração automática",
            "Detecção do rosto","Presença do rosto","Rastreamento do rosto","Resolução original","FPS original",
            "Perfil de rastreamento","Economia de bateria","Desempenho","Qualidade",
            "Abertura máxima dos olhos (0 = sem limite)",
            "Quantidade de pontos faciais na prévia (32–478)",
            "O modelo ainda calcula os 478 pontos internamente; esta opção reduz apenas os pontos desenhados no diagnóstico."
        };
        String[] en = {
            "Home","Advanced","Start floating avatar","Stop overlay and tracking",
            "Camera / FaceTrack — restart and check session","Calibrate FaceTrack now (look straight for 1 second)",
            "Restart camera now","Microphone (volume lip sync)","Ignore touches (pass-through)",
            "Gaze follows screen touch (optional / ADB)","Configure Wi-Fi debugging / touch gaze",
            "Open folder / permissions","Scan models in /vtuberdroid","Select model JSON file (.model3.json)",
            "FaceTrack visual diagnostics (camera + landmarks)","Advanced settings","App theme",
            "Camera","Camera resolution","Camera FPS","Live2D renderer FPS","Live2D physics FPS",
            "App language","Automatic (system language)","Português","Save settings",
            "Face tracking sensitivity","Head movement (left/right)","Head tilt (up/down)","Eye blinking",
            "Mouth opening","Gaze direction","Expressions (eyebrows, smile and eyes)","Motion smoothing",
            "Automatic recentering","Face detection","Face presence","Face tracking","Original resolution","Original FPS",
            "Tracking profile","Battery saver","Performance","Quality",
            "Maximum eye openness (0 = no limit)",
            "Face points in preview (32–478)",
            "The model still computes all 478 points internally; this option only reduces the points drawn in diagnostics."
        };
        String[] fr = {
            "Accueil","Avancé","Démarrer l’avatar flottant","Arrêter la superposition et le suivi",
            "Caméra / FaceTrack — redémarrer et vérifier la session","Calibrer FaceTrack maintenant (regarder droit devant pendant 1 seconde)",
            "Redémarrer la caméra maintenant","Microphone (synchronisation labiale par volume)","Ignorer les touchers (transparence)",
            "Le regard suit le toucher à l’écran (optionnel / ADB)","Configurer le débogage Wi-Fi / le regard tactile",
            "Ouvrir le dossier / les autorisations","Rechercher des modèles dans /vtuberdroid","Sélectionner le fichier JSON du modèle (.model3.json)",
            "Diagnostic visuel FaceTrack (caméra + points)","Paramètres avancés","Thème de l’application",
            "Caméra","Résolution de la caméra","FPS de la caméra","FPS du moteur Live2D","FPS de la physique Live2D",
            "Langue de l’application","Automatique (langue du système)","Português","Enregistrer les paramètres",
            "Sensibilité du suivi du visage","Mouvement de la tête (gauche/droite)","Inclinaison de la tête (haut/bas)","Clignement des yeux",
            "Ouverture de la bouche","Direction du regard","Expressions (sourcils, sourire et yeux)","Lissage du mouvement",
            "Recentrage automatique","Détection du visage","Présence du visage","Suivi du visage","Résolution d’origine","FPS d’origine",
            "Profil de suivi","Économie de batterie","Performance","Qualité",
            "Ouverture maximale des yeux (0 = sans limite)",
            "Points du visage dans l’aperçu (32–478)",
            "Le modèle calcule toujours les 478 points en interne ; cette option réduit uniquement les points affichés dans le diagnostic."
        };
        String[] es = {
            "Inicio","Avanzado","Iniciar avatar flotante","Detener overlay y seguimiento",
            "Cámara / FaceTrack — reiniciar y comprobar sesión","Calibrar FaceTrack ahora (mirar al frente durante 1 segundo)",
            "Reiniciar cámara ahora","Micrófono (sincronización labial por volumen)","Ignorar toques (paso directo)",
            "La mirada sigue el toque en pantalla (opcional / ADB)","Configurar depuración Wi-Fi / mirada táctil",
            "Abrir carpeta / permisos","Buscar modelos en /vtuberdroid","Seleccionar archivo JSON del modelo (.model3.json)",
            "Diagnóstico visual FaceTrack (cámara + puntos)","Configuración avanzada","Tema de la aplicación",
            "Cámara","Resolución de cámara","FPS de cámara","FPS del renderizador Live2D","FPS de la física Live2D",
            "Idioma de la aplicación","Automático (idioma del sistema)","Português","Guardar configuración",
            "Sensibilidad del seguimiento facial","Movimiento de cabeza (izquierda/derecha)","Inclinación de cabeza (arriba/abajo)",
            "Parpadeo","Apertura de boca","Dirección de la mirada","Expresiones (cejas, sonrisa y ojos)","Suavizado del movimiento",
            "Recentrado automático","Detección de rostro","Presencia del rostro","Seguimiento del rostro","Resolución original","FPS original",
            "Perfil de seguimiento","Ahorro de batería","Rendimiento","Calidad",
            "Apertura máxima de los ojos (0 = sin límite)",
            "Puntos faciales en la vista previa (32–478)",
            "El modelo sigue calculando los 478 puntos internamente; esta opción solo reduce los puntos dibujados en el diagnóstico."
        };
        for (int i=0; i<pt.length; i++) {
            if (pt[i].equals(source)) {
                if ("en".equals(lang)) return en[i];
                if ("es".equals(lang)) return es[i];
                if ("fr".equals(lang)) return fr[i];
                return source;
            }
        }
        return translateExtra(lang, source);
    }


    private static String translateExtra(String lang, String source) {
        String[] keys = new String[] {"Parar","Live2D overlay ativo","Geral","Câmera e resolução","Gráficos e desempenho","Modelo e memória","Sensibilidade e FaceTrack","Calibração e detecção facial","Controles do modelo","Diagnóstico e ferramentas","Français","Configurações avançadas","A câmera usa a melhor saída compatível dentro do limite de entrada do FaceTrack (até 640×480). O aplicativo requer Android 9 (API 28) ou superior.","Perfil de rastreamento","Idioma do aplicativo","Automático (idioma do sistema)","Português","Tema do aplicativo","Automático do sistema","Claro","Escuro","Frontal","Traseira","Resolução máxima do FaceTrack","Resolução original (até 640×480)","FPS original","FPS do renderizador Live2D","FPS da física Live2D","Resolução máxima das texturas (4096 preserva texturas Live2D originais)","Orçamento de memória de texturas","Movimento da cabeça (esquerda/direita)","Inclinação da cabeça (cima/baixo)","Piscar dos olhos","Abertura da boca","Direção do olhar","Expressões (sobrancelhas, sorriso e olhos)","Suavização do movimento","Recalibração automática","Fixo — não recalibrar automaticamente","A cada 2 segundos","A cada 5 segundos","A cada 10 segundos","Somente quando perder o rosto","Vincular os olhos quando o rosto estiver virado","Ângulo para vincular os olhos","Ajuste fino do rastreamento (ganho, zona morta, inversão)","Controles do modelo (roupas, acessórios, partes e parâmetros)","Pré-visualização e pontos do FaceTrack","Depuração ADB / olhar por toque","Salvar diagnóstico e logs","Configurações salvas."};
        String[] en = new String[] {"Stop","Live2D overlay active","General","Camera and resolution","Graphics and performance","Model and memory","Sensitivity and FaceTrack","Calibration and face detection","Model controls","Diagnostics and tools","French","Advanced settings","The camera uses the best compatible output within the FaceTrack input limit (up to 640×480). Android 9 (API 28) or later is required.","Tracking profile","App language","Automatic (system language)","Portuguese","App theme","System default","Light","Dark","Front","Rear","FaceTrack maximum resolution","Original resolution (up to 640×480)","Original FPS","Live2D renderer FPS","Live2D physics FPS","Maximum texture resolution (4096 preserves original Live2D textures)","Texture memory budget","Head movement (left/right)","Head tilt (up/down)","Eye blinking","Mouth opening","Gaze direction","Expressions (eyebrows, smile and eyes)","Motion smoothing","Automatic recalibration","Fixed — do not recalibrate automatically","Every 2 seconds","Every 5 seconds","Every 10 seconds","Only when the face is lost","Link eyes when the face is turned","Eye-link angle","Tracking fine-tuning (gain, dead zone, inversion)","Model controls (clothing, accessories, parts and parameters)","FaceTrack preview and landmarks","ADB debugging / touch gaze","Save diagnostics and logs","Settings saved."};
        String[] es = new String[] {"Detener","Superposición Live2D activa","General","Cámara y resolución","Gráficos y rendimiento","Modelo y memoria","Sensibilidad y FaceTrack","Calibración y detección facial","Controles del modelo","Diagnóstico y herramientas","Francés","Configuración avanzada","La cámara usa la mejor salida compatible dentro del límite de entrada de FaceTrack (hasta 640×480). Se requiere Android 9 (API 28) o posterior.","Perfil de seguimiento","Idioma de la aplicación","Automático (idioma del sistema)","Portugués","Tema de la aplicación","Automático del sistema","Claro","Oscuro","Frontal","Trasera","Resolución máxima de FaceTrack","Resolución original (hasta 640×480)","FPS original","FPS del renderizador Live2D","FPS de física Live2D","Resolución máxima de texturas (4096 conserva las texturas Live2D originales)","Límite de memoria de texturas","Movimiento de cabeza (izquierda/derecha)","Inclinación de cabeza (arriba/abajo)","Parpadeo","Apertura de boca","Dirección de la mirada","Expresiones (cejas, sonrisa y ojos)","Suavizado del movimiento","Recalibración automática","Fijo — no recalibrar automáticamente","Cada 2 segundos","Cada 5 segundos","Cada 10 segundos","Solo cuando se pierda el rostro","Vincular los ojos cuando el rostro esté girado","Ángulo para vincular los ojos","Ajuste fino del seguimiento (ganancia, zona muerta, inversión)","Controles del modelo (ropa, accesorios, partes y parámetros)","Vista previa y puntos de FaceTrack","Depuración ADB / mirada táctil","Guardar diagnóstico y registros","Configuración guardada."};
        String[] fr = new String[] {"Arrêter","Superposition Live2D active","Général","Caméra et résolution","Graphismes et performances","Modèle et mémoire","Sensibilité et FaceTrack","Calibration et détection du visage","Contrôles du modèle","Diagnostic et outils","Français","Paramètres avancés","La caméra utilise la meilleure sortie compatible dans la limite d’entrée de FaceTrack (jusqu’à 640×480). Android 9 (API 28) ou version ultérieure est requis.","Profil de suivi","Langue de l’application","Automatique (langue du système)","Portugais","Thème de l’application","Automatique du système","Clair","Sombre","Avant","Arrière","Résolution maximale de FaceTrack","Résolution d’origine (jusqu’à 640×480)","FPS d’origine","FPS du moteur Live2D","FPS de la physique Live2D","Résolution maximale des textures (4096 conserve les textures Live2D originales)","Budget mémoire des textures","Mouvement de la tête (gauche/droite)","Inclinaison de la tête (haut/bas)","Clignement des yeux","Ouverture de la bouche","Direction du regard","Expressions (sourcils, sourire et yeux)","Lissage du mouvement","Recalibrage automatique","Fixe — ne pas recalibrer automatiquement","Toutes les 2 secondes","Toutes les 5 secondes","Toutes les 10 secondes","Uniquement lorsque le visage est perdu","Lier les yeux lorsque le visage est tourné","Angle de liaison des yeux","Réglage fin du suivi (gain, zone morte, inversion)","Contrôles du modèle (vêtements, accessoires, parties et paramètres)","Aperçu et points FaceTrack","Débogage ADB / regard tactile","Enregistrer le diagnostic et les journaux","Paramètres enregistrés."};
        for (int i = 0; i < keys.length; i++) {
            if (keys[i].equals(source)) {
                if ("en".equals(lang)) return en[i];
                if ("es".equals(lang)) return es[i];
                if ("fr".equals(lang)) return fr[i];
            }
        }
        if ("Configuração inicial — escolha um perfil".equals(source)) {
            return "en".equals(lang) ? "Initial setup — choose a profile"
                    : "es".equals(lang) ? "Configuración inicial — elige un perfil"
                    : "Configuration initiale — choisissez un profil";
        }
        if (source.startsWith("Economia de bateria\\nMenor resolução")) {
            return "en".equals(lang) ? "Battery saver\\nLower tracking resolution, capture/rendering at 15 FPS, physics at 30 FPS and textures up to 240 px."
                    : "es".equals(lang) ? "Ahorro de batería\\nMenor resolución de seguimiento, captura/renderizado a 15 FPS, física a 30 FPS y texturas de hasta 240 px."
                    : "Économie de batterie\\nRésolution de suivi réduite, capture/rendu à 15 FPS, physique à 30 FPS et textures jusqu’à 240 px.";
        }
        if (source.startsWith("Desempenho\\nCaptura reduzida")) {
            return "en".equals(lang) ? "Performance\\nReduced capture to target 60 FPS, physics at 30 FPS and textures up to 512 px. Preview points can be adjusted in Advanced."
                    : "es".equals(lang) ? "Rendimiento\\nCaptura reducida para buscar 60 FPS, física a 30 FPS y texturas de hasta 512 px. Los puntos de vista previa se ajustan en Avanzado."
                    : "Performance\\nCapture réduite pour viser 60 FPS, physique à 30 FPS et textures jusqu’à 512 px. Les points d’aperçu se règlent dans Avancé.";
        }
        if (source.startsWith("Qualidade\\nUsa a maior resolução")) {
            return "en".equals(lang) ? "Quality\\nUses the highest detected camera resolution and targets 60 FPS, respecting the configured texture limit."
                    : "es".equals(lang) ? "Calidad\\nUsa la mayor resolución de cámara detectada y busca 60 FPS, respetando el límite de texturas configurado."
                    : "Qualité\\nUtilise la résolution de caméra détectée la plus élevée et vise 60 FPS, en respectant la limite de textures configurée.";
        }
        return translateScreenExtra(lang, source);
    }


    private static String translateSettingsExtra(String lang, String source) {
        String[] keys = new String[] {"Buscar parte ou parâmetro","Partes (roupas, acessórios, camadas)","Parâmetros","Modelo: ","FPS da câmera","FPS do renderizador Live2D","FPS da física Live2D","Resolução original (até 640×480)","160 × 120","320 × 240","480 × 360","640 × 360 (16:9)","640 × 480 (4:3)","12 FPS","15 FPS","24 FPS","30 FPS (padrão)","30 FPS (recomendado)","15 FPS (instável)","40 FPS","50 FPS","60 FPS","240 px (economia)","512 px","1024 px","2048 px","4096 px (original)","32 MB","64 MB (padrão)","80 MB","100 MB","Piscar dos olhos","Sensibilidade do microfone","Filtro de ruído do microfone","Confiança mínima do detector facial (valores maiores evitam falsos positivos, mas podem perder o rosto em luz ruim)","Detecção do rosto","Presença do rosto","Rastreamento do rosto","Quantidade de pontos faciais na prévia (32–478)","pontos","Salvar configurações"};
        String[] en = new String[] {"Search parts or parameters","Parts (clothing, accessories, layers)","Parameters","Model: ","Camera FPS","Live2D renderer FPS","Live2D physics FPS","Original resolution (up to 640×480)","160 × 120","320 × 240","480 × 360","640 × 360 (16:9)","640 × 480 (4:3)","12 FPS","15 FPS","24 FPS","30 FPS (default)","30 FPS (recommended)","15 FPS (unstable)","40 FPS","50 FPS","60 FPS","240 px (saver)","512 px","1024 px","2048 px","4096 px (original)","32 MB","64 MB (default)","80 MB","100 MB","Eye blinking","Microphone sensitivity","Microphone noise filter","Minimum face detector confidence (higher values reduce false positives but may lose the face in poor lighting)","Face detection","Face presence","Face tracking","Face points in preview (32–478)","points","Save settings"};
        String[] es = new String[] {"Buscar partes o parámetros","Partes (ropa, accesorios, capas)","Parámetros","Modelo: ","FPS de cámara","FPS del renderizador Live2D","FPS de física Live2D","Resolución original (hasta 640×480)","160 × 120","320 × 240","480 × 360","640 × 360 (16:9)","640 × 480 (4:3)","12 FPS","15 FPS","24 FPS","30 FPS (predeterminado)","30 FPS (recomendado)","15 FPS (inestable)","40 FPS","50 FPS","60 FPS","240 px (ahorro)","512 px","1024 px","2048 px","4096 px (original)","32 MB","64 MB (predeterminado)","80 MB","100 MB","Parpadeo","Sensibilidad del micrófono","Filtro de ruido del micrófono","Confianza mínima del detector facial (valores más altos evitan falsos positivos, pero pueden perder el rostro con poca luz)","Detección del rostro","Presencia del rostro","Seguimiento del rostro","Puntos faciales en vista previa (32–478)","puntos","Guardar configuración"};
        String[] fr = new String[] {"Rechercher des parties ou des paramètres","Parties (vêtements, accessoires, couches)","Paramètres","Modèle : ","FPS de la caméra","FPS du moteur Live2D","FPS de la physique Live2D","Résolution d’origine (jusqu’à 640×480)","160 × 120","320 × 240","480 × 360","640 × 360 (16:9)","640 × 480 (4:3)","12 FPS","15 FPS","24 FPS","30 FPS (par défaut)","30 FPS (recommandé)","15 FPS (instable)","40 FPS","50 FPS","60 FPS","240 px (économie)","512 px","1024 px","2048 px","4096 px (original)","32 Mo","64 Mo (par défaut)","80 Mo","100 Mo","Clignement des yeux","Sensibilité du microphone","Filtre anti-bruit du microphone","Confiance minimale du détecteur de visage (des valeurs plus élevées réduisent les faux positifs, mais peuvent perdre le visage en faible luminosité)","Détection du visage","Présence du visage","Suivi du visage","Points du visage dans l’aperçu (32–478)","points","Enregistrer les paramètres"};
        for (int i = 0; i < keys.length; i++) {
            if (keys[i].equals(source)) {
                if ("en".equals(lang)) return en[i];
                if ("es".equals(lang)) return es[i];
                if ("fr".equals(lang)) return fr[i];
            }
        }
        return source;
    }

    private static String translateScreenExtra(String lang, String source) {
        String[] keys = new String[] {"Resolução da câmera não identificada","Principal","Avançada","Iniciando personagem flutuante","Redefinir posição e tamanho do personagem","Modelos Live2D","Cada entrada representa um arquivo .model3.json. Texturas, motions, expressions e physics pertencem ao modelo e não aparecem como personagens separados.","Sair e encerrar todos os processos","Opções do modelo — expressões / variantes","Parar expressões / voltar ao padrão","Falha ao ler opções do modelo","Cabelos, roupas e acessórios","Partes nativas Cubism","Mostrar todas as partes nativas","Variantes por expressão (.exp3.json)","Ativo","Desativar todas as variantes por expressão","Falha ao carregar peças do modelo","Animações do modelo","Falha ao ler motions","Componentes do modelo","Não foi possível ler o JSON","Permita exibir sobre outros apps e toque em iniciar novamente.","Não foi possível iniciar o personagem flutuante.","Conceder acesso ao armazenamento","Remover todos os ajustes deste modelo","Nenhum modelo foi carregado ainda. Abra o avatar uma vez e volte aqui.","Ajuste fino do rastreamento","Restaurar todos os ajustes","Inverter direção","Depuração Wi-Fi • olhar por toque","Abrir / instalar Shizuku","Conectar e iniciar captura ADB","Parar captura ADB","Captura desligada. Nenhuma coordenada está sendo lida.","Inclinar a cabeça junto com a personagem (rotação lateral)","Recentrar quando o rosto sair do enquadramento","Olhar acompanha onde toco na tela (ADB opcional)","Ativar gravação persistente de logs e diagnósticos"};
        String[] en = new String[] {"Camera resolution not detected","Home","Advanced","Starting floating avatar","Reset avatar position and size","Live2D models","Each entry represents a .model3.json file. Textures, motions, expressions, and physics belong to the model and are not listed as separate characters.","Exit and stop all processes","Model options — expressions / variants","Stop expressions / restore default","Could not read model options","Hair, clothing, and accessories","Native Cubism parts","Show all native parts","Expression variants (.exp3.json)","Enabled","Disable all expression variants","Could not load model parts","Model animations","Could not read motions","Model components","Could not read JSON","Allow display over other apps, then tap Start again.","Could not start the floating avatar.","Grant storage access","Remove all adjustments for this model","No model has been loaded yet. Open the avatar once, then return here.","Tracking fine-tuning","Restore all settings","Invert direction","Wi-Fi debugging • touch gaze","Open / install Shizuku","Connect and start ADB capture","Stop ADB capture","Capture is off. No coordinates are being read.","Tilt the avatar with the head (roll)","Recenter when the face leaves the frame","Gaze follows where I touch the screen (optional ADB)","Enable persistent logs and diagnostics"};
        String[] es = new String[] {"No se detectó la resolución de la cámara","Inicio","Avanzado","Iniciando avatar flotante","Restablecer posición y tamaño del avatar","Modelos Live2D","Cada entrada representa un archivo .model3.json. Las texturas, motions, expressions y physics pertenecen al modelo y no aparecen como personajes separados.","Salir y detener todos los procesos","Opciones del modelo — expresiones / variantes","Detener expresiones / volver al valor predeterminado","No se pudieron leer las opciones del modelo","Cabello, ropa y accesorios","Partes nativas de Cubism","Mostrar todas las partes nativas","Variantes por expresión (.exp3.json)","Activo","Desactivar todas las variantes por expresión","No se pudieron cargar las partes del modelo","Animaciones del modelo","No se pudieron leer las motions","Componentes del modelo","No se pudo leer el JSON","Permite mostrar sobre otras aplicaciones y vuelve a tocar Iniciar.","No se pudo iniciar el avatar flotante.","Conceder acceso al almacenamiento","Eliminar todos los ajustes de este modelo","Todavía no se ha cargado ningún modelo. Abre el avatar una vez y vuelve aquí.","Ajuste fino del seguimiento","Restaurar todos los ajustes","Invertir dirección","Depuración Wi-Fi • mirada táctil","Abrir / instalar Shizuku","Conectar e iniciar captura ADB","Detener captura ADB","La captura está desactivada. No se están leyendo coordenadas.","Inclinar el avatar junto con la cabeza (rotación lateral)","Recentrar cuando el rostro salga del encuadre","La mirada sigue dónde toco la pantalla (ADB opcional)","Activar el registro persistente de logs y diagnósticos"};
        String[] fr = new String[] {"Résolution de la caméra non détectée","Accueil","Avancé","Démarrage de l’avatar flottant","Réinitialiser la position et la taille de l’avatar","Modèles Live2D","Chaque entrée représente un fichier .model3.json. Les textures, motions, expressions et physics appartiennent au modèle et ne sont pas affichés comme des personnages séparés.","Quitter et arrêter tous les processus","Options du modèle — expressions / variantes","Arrêter les expressions / rétablir les valeurs par défaut","Impossible de lire les options du modèle","Cheveux, vêtements et accessoires","Parties natives Cubism","Afficher toutes les parties natives","Variantes d’expression (.exp3.json)","Activé","Désactiver toutes les variantes d’expression","Impossible de charger les parties du modèle","Animations du modèle","Impossible de lire les motions","Composants du modèle","Impossible de lire le JSON","Autorisez l’affichage par-dessus les autres applications, puis appuyez à nouveau sur Démarrer.","Impossible de démarrer l’avatar flottant.","Autoriser l’accès au stockage","Supprimer tous les réglages de ce modèle","Aucun modèle n’a encore été chargé. Ouvrez l’avatar une fois, puis revenez ici.","Réglage fin du suivi","Restaurer tous les réglages","Inverser la direction","Débogage Wi-Fi • regard tactile","Ouvrir / installer Shizuku","Connecter et démarrer la capture ADB","Arrêter la capture ADB","Capture désactivée. Aucune coordonnée n’est lue.","Incliner l’avatar avec la tête (rotation latérale)","Recentrer lorsque le visage sort du cadre","Le regard suit l’endroit où je touche l’écran (ADB facultatif)","Activer l’enregistrement permanent des journaux et diagnostics"};
        for (int i = 0; i < keys.length; i++) {
            if (keys[i].equals(source)) {
                if ("en".equals(lang)) return en[i];
                if ("es".equals(lang)) return es[i];
                if ("fr".equals(lang)) return fr[i];
            }
        }
        return translateSettingsExtra(lang, source);
    }
    /**
     * The 0.20 stable FaceTrack restore defaults to the selfie camera once.
     * Preserve all other user preferences; the facing can still be changed in settings.
     */
    public static void migrateStable020CameraDefault(Context context) {
        SharedPreferences preferences = prefs(context);
        if (!preferences.getBoolean("camera_original_defaults_applied", false)) {
            preferences.edit().putString(CAMERA_SIZE, "original").putString(CAMERA_FPS, "0")
                    .putBoolean("camera_original_defaults_applied", true).apply();
        }
        if (!preferences.getBoolean("facetrack_stable_020_camera_default_applied", false)) {
            preferences.edit()
                    .putString(CAMERA_FACING, "front")
                    .putInt(SENSITIVITY_BLINK, 100)
                    .putBoolean("facetrack_stable_020_camera_default_applied", true)
                    .apply();
        }
    }
    /** Applies a complete camera/render preset while preserving unrelated user settings. */
    public static void applyTrackingProfile(Context context, String profile, String detectedMaxSize) {
        SharedPreferences preferences = prefs(context);
        String selected = profile == null ? "performance" : profile;
        String maxSize = detectedMaxSize;
        if (maxSize == null || maxSize.trim().isEmpty()) maxSize = "640x480";
        maxSize = clampCameraSize(maxSize);
        SharedPreferences.Editor editor = preferences.edit()
                .putString(TRACKING_PROFILE, selected);
        if ("battery".equals(selected)) {
            editor.putString(CAMERA_SIZE, "320x240")
                    .putString(CAMERA_FPS, "15")
                    .putString(RENDER_FPS, "15")
                    .putString(PHYSICS_FPS, "30")
                    .putString(TEXTURE_SIDE, "240")
                    .putInt(MAX_TRACKING_LANDMARKS, 64);
        } else if ("quality".equals(selected)) {
            editor.putString(CAMERA_SIZE, maxSize)
                    .putString(CAMERA_FPS, "60")
                    .putString(RENDER_FPS, "60")
                    .putString(PHYSICS_FPS, "60")
                    .putInt(MAX_TRACKING_LANDMARKS, 478);
        } else {
            // Keep a 60 FPS avatar render target, but avoid asking the face
            // detector to process 640x480 camera frames at 60 FPS on mid/low-end phones.
            editor.putString(CAMERA_SIZE, "480x360")
                    .putString(CAMERA_FPS, "30")
                    .putString(RENDER_FPS, "60")
                    .putString(PHYSICS_FPS, "30")
                    .putString(TEXTURE_SIDE, "512")
                    .putInt(MAX_TRACKING_LANDMARKS, 160);
        }
        editor.apply();
    }

    /** One-time migration: align existing installations with the new profile texture/preview defaults. */
    public static void migrateProfileTextureAndPointDefaults(Context context) {
        SharedPreferences preferences = prefs(context);
        final String marker = "profile_texture_point_defaults_v1";
        if (preferences.getBoolean(marker, false)) return;
        String profile = preferences.getString(TRACKING_PROFILE, "performance");
        SharedPreferences.Editor editor = preferences.edit();
        if ("battery".equals(profile)) {
            editor.putString(TEXTURE_SIDE, "240")
                    .putInt(MAX_TRACKING_LANDMARKS, 64);
        } else if ("quality".equals(profile)) {
            editor.putInt(MAX_TRACKING_LANDMARKS, 478);
        } else {
            editor.putString(TEXTURE_SIDE, "512")
                    .putInt(MAX_TRACKING_LANDMARKS, 160);
        }
        // The former 15 FPS physics preset caused unstable Cubism simulations.
        // Migrate that old default to 30 FPS without changing camera/render FPS.
        if (("battery".equals(profile) || "performance".equals(profile))
                && "15".equals(preferences.getString(PHYSICS_FPS, "30"))) {
            editor.putString(PHYSICS_FPS, "30");
        }
        editor.putBoolean(marker, true).apply();
    }

    public static SharedPreferences prefs(Context c) {
        initializeConfig(c);
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
    public static String string(Context c, String key, String fallback) {
        return prefs(c).getString(key, fallback);
    }
    public static int integer(Context c, String key, int fallback) {
        return prefs(c).getInt(key, fallback);
    }
    public static boolean bool(Context c, String key, boolean fallback) {
        return prefs(c).getBoolean(key, fallback);
    }
    /**
     * Face Landmarker input is intentionally capped at 640x480. Older saved
     * 720p/1080p/2K/4K preferences are scaled down here, preserving aspect ratio
     * instead of opening a high-resolution Camera2 stream only to discard pixels.
     */
    public static String clampCameraSize(String value) {
        if (value == null || value.trim().isEmpty() || "original".equalsIgnoreCase(value)) {
            return "original";
        }
        try {
            String[] parts = value.toLowerCase(Locale.US).split("x", 2);
            if (parts.length != 2) return "640x480";
            int width = Integer.parseInt(parts[0].trim());
            int height = Integer.parseInt(parts[1].trim());
            int[] fitted = CameraSizeMath.fitWithinTrackingLimit(width, height);
            return fitted[0] + "x" + fitted[1];
        } catch (RuntimeException ignored) {
            return "640x480";
        }
    }
    public static int cameraWidth(Context c) {
        String value = clampCameraSize(string(c, CAMERA_SIZE, "original"));
        if ("original".equals(value)) return 0;
        try { return Integer.parseInt(value.substring(0, value.indexOf('x'))); }
        catch (RuntimeException ignored) { return 640; }
    }
    public static int cameraHeight(Context c) {
        String value = clampCameraSize(string(c, CAMERA_SIZE, "original"));
        if ("original".equals(value)) return 0;
        try { return Integer.parseInt(value.substring(value.indexOf('x') + 1)); }
        catch (RuntimeException ignored) { return 480; }
    }
    private static int parseStringInt(Context c, String key, int fallback) {
        try { return Integer.parseInt(string(c, key, String.valueOf(fallback))); }
        catch (Exception ignored) { return fallback; }
    }
    public static int cameraFps(Context c) { return parseStringInt(c, CAMERA_FPS, 0); }
    public static int renderFps(Context c) { return parseStringInt(c, RENDER_FPS, 30); }
    public static int physicsFps(Context c) { return parseStringInt(c, PHYSICS_FPS, 30); }
    public static int textureSide(Context c) { return parseStringInt(c, TEXTURE_SIDE, 2048); }
    public static int textureBudget(Context c) { return Math.min(100, Math.max(16, parseStringInt(c, TEXTURE_BUDGET, 64))); }
    public static float headSensitivity(Context c) { return integer(c, SENSITIVITY_HEAD, 150) / 100.0f; }
    public static float pitchSensitivity(Context c) { return integer(c, SENSITIVITY_PITCH, 175) / 100.0f; }
    public static float blinkSensitivity(Context c) { return integer(c, SENSITIVITY_BLINK, 100) / 100.0f; }
    public static float mouthSensitivity(Context c) { return integer(c, SENSITIVITY_MOUTH, 150) / 100.0f; }
    public static float gazeSensitivity(Context c) { return integer(c, SENSITIVITY_GAZE, 135) / 100.0f; }
    public static float expressionSensitivity(Context c) { return integer(c, SENSITIVITY_EXPRESSION, 160) / 100.0f; }
    public static float smoothing(Context c) { return integer(c, SMOOTHING, 40) / 100.0f; }
    public static boolean linkBlinkWhenTurned(Context c) {
        // Independent eyelid tracking is safer when one eye becomes oblique or occluded.
        // Users can still opt into conservative linking in Advanced settings.
        return bool(c, LINK_BLINK_WHEN_TURNED, false);
    }
    /** 0 disables the cap; otherwise eye openness is capped to this percentage. */
    public static int maxEyeOpen(Context c) {
        return Math.max(0, Math.min(100, integer(c, MAX_EYE_OPEN, 0)));
    }
    /** Number of facial landmarks forwarded to the diagnostic preview, not the MediaPipe inference mesh. */
    public static int maxTrackingLandmarks(Context c) {
        return Math.max(32, Math.min(478, integer(c, MAX_TRACKING_LANDMARKS, 478)));
    }
    public static float blinkLinkAngle(Context c) {
        return integer(c, BLINK_LINK_ANGLE, 28);
    }
    public static float faceDetectionConfidence(Context c) {
        return integer(c, FACE_DETECTION_CONFIDENCE, 40) / 100.0f;
    }
    public static float facePresenceConfidence(Context c) {
        return integer(c, FACE_PRESENCE_CONFIDENCE, 40) / 100.0f;
    }
    public static float faceTrackingConfidence(Context c) {
        return integer(c, FACE_TRACKING_CONFIDENCE, 35) / 100.0f;
    }
}
