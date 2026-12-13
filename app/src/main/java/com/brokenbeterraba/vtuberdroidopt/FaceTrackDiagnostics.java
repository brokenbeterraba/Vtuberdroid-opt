package com.brokenbeterraba.vtuberdroidopt;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import com.google.mediapipe.tasks.components.containers.NormalizedLandmark;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Foreground-only development preview. Frames are never saved or broadcast. */
public final class FaceTrackDiagnostics {
    private static final Object LOCK = new Object();
    private static boolean enabled;
    private static Bitmap frame;
    private static float[] points;
    private static Map<String, Float> blendshapes = new HashMap<>();
    private static int rotation, sourceWidth, sourceHeight;
    private static String state = "Aguardando câmera";
    private static float yaw, pitch, roll;
    private static long frameAtMs, resultAtMs;
    private FaceTrackDiagnostics() { }

    public static void setEnabled(boolean value) {
        synchronized (LOCK) {
            enabled = value;
            if (!value) {
                if (frame != null && !frame.isRecycled()) frame.recycle();
                frame = null; points = null; blendshapes.clear();
                state = "Diagnóstico pausado";
            } else state = "Aguardando quadro da câmera";
        }
    }
    public static void publishFrame(Bitmap source, int inputRotation) {
        if (source == null || source.isRecycled()) return;
        synchronized (LOCK) {
            if (!enabled) return;
            Bitmap copy;
            try { copy = source.copy(Bitmap.Config.ARGB_8888, false); }
            catch (Throwable ignored) { return; }
            if (frame != null && !frame.isRecycled()) frame.recycle();
            frame = copy;
            rotation = ((inputRotation % 360) + 360) % 360;
            sourceWidth = source.getWidth(); sourceHeight = source.getHeight();
            frameAtMs = android.os.SystemClock.elapsedRealtime();
            state = "Quadro recebido; aguardando resultado do FaceLandmarker";
        }
    }
    public static void publishNoFace(int inputRotation, int width, int height) {
        synchronized (LOCK) {
            if (!enabled) return;
            rotation = ((inputRotation % 360) + 360) % 360;
            sourceWidth = width; sourceHeight = height;
            points = null; blendshapes.clear();
            resultAtMs = android.os.SystemClock.elapsedRealtime();
            state = "INFERÊNCIA CONCLUÍDA — NENHUM ROSTO";
        }
    }
    public static void publishFace(List<NormalizedLandmark> landmarks, Map<String, Float> values,
                                   int inputRotation, int width, int height,
                                   float headYaw, float headPitch, float headRoll) {
        synchronized (LOCK) {
            if (!enabled) return;
            if (landmarks == null || landmarks.isEmpty()) {
                points = null; state = "INFERÊNCIA CONCLUÍDA — NENHUM ROSTO";
            } else {
                float[] xy = new float[landmarks.size() * 2];
                for (int i=0;i<landmarks.size();i++) {
                    xy[i*2] = landmarks.get(i).x();
                    xy[i*2+1] = landmarks.get(i).y();
                }
                points = xy; state = "ROSTO DETECTADO — " + landmarks.size() + " pontos";
            }
            blendshapes = values == null ? new HashMap<>() : new HashMap<>(values);
            rotation = ((inputRotation % 360) + 360) % 360;
            sourceWidth = width; sourceHeight = height;
            yaw = headYaw; pitch = headPitch; roll = headRoll;
            resultAtMs = android.os.SystemClock.elapsedRealtime();
        }
    }
    public static void draw(Canvas canvas, int viewWidth, int viewHeight) {
        synchronized (LOCK) {
            canvas.drawColor(Color.rgb(12,16,24));
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
            p.setTextSize(30); p.setColor(Color.WHITE);
            canvas.drawText("FaceTrack • entrada real do modelo",24,42,p);
            p.setTextSize(22); p.setColor(Color.LTGRAY);
            canvas.drawText("Sem espelhamento • rotação: "+rotation+"° • "+sourceWidth+"×"+sourceHeight,24,76,p);
            if (frame != null && !frame.isRecycled()) {
                int rw=(rotation==90||rotation==270)?frame.getHeight():frame.getWidth();
                int rh=(rotation==90||rotation==270)?frame.getWidth():frame.getHeight();
                float aw=Math.max(1,viewWidth-32), ah=Math.max(1,viewHeight-340);
                float scale=Math.min(aw/rw,ah/rh);
                canvas.save(); canvas.translate(viewWidth*.5f,105+ah*.5f);
                canvas.rotate(rotation); canvas.scale(scale,scale);
                float left=-frame.getWidth()*.5f, top=-frame.getHeight()*.5f;
                canvas.drawBitmap(frame,left,top,null);
                if(points!=null){
                    Paint dot=new Paint(Paint.ANTI_ALIAS_FLAG);
                    for(int i=0;i+1<points.length;i+=2){
                        int n=i/2;
                        dot.setColor(isEye(n)?Color.YELLOW:isMouth(n)?Color.MAGENTA:isNose(n)?Color.GREEN:Color.CYAN);
                        canvas.drawCircle(left+points[i]*frame.getWidth(),top+points[i+1]*frame.getHeight(),
                                Math.max(1.5f,2.2f/scale),dot);
                    }
                }
                canvas.restore();
            }
            p.setTextSize(24); p.setColor(points==null?Color.rgb(255,190,80):Color.rgb(110,255,160));
            canvas.drawText(state,24,viewHeight-245,p);
            p.setTextSize(20); p.setColor(Color.WHITE);
            canvas.drawText(String.format(java.util.Locale.US,"Pose (graus): yaw %.1f  pitch %.1f  roll %.1f",yaw,pitch,roll),24,viewHeight-210,p);
            drawValue(canvas,p,"Piscar olho esquerdo","eyeBlinkLeft",24,viewHeight-174);
            drawValue(canvas,p,"Piscar olho direito","eyeBlinkRight",24,viewHeight-142);
            drawValue(canvas,p,"Abertura da mandíbula","jawOpen",24,viewHeight-110);
            drawValue(canvas,p,"Sorriso esquerdo","mouthSmileLeft",24,viewHeight-78);
            drawValue(canvas,p,"Sorriso direito","mouthSmileRight",24,viewHeight-46);
            p.setTextSize(17); p.setColor(Color.LTGRAY);
            long now=android.os.SystemClock.elapsedRealtime();
            canvas.drawText("Idade quadro: "+(frameAtMs==0?"—":(now-frameAtMs)+" ms")
                    +" • resultado: "+(resultAtMs==0?"—":(now-resultAtMs)+" ms"),24,viewHeight-14,p);
        }
    }
    private static void drawValue(Canvas c,Paint p,String label,String key,float x,float y){
        Float v=blendshapes.get(key); p.setColor(Color.LTGRAY); c.drawText(label+":",x,y,p);
        p.setColor(Color.WHITE); c.drawText(v==null?"—":String.format(java.util.Locale.US,"%.3f",v),x+330,y,p);
    }
    private static boolean isEye(int i){return i>=33&&i<=133||i>=362&&i<=398||i>=159&&i<=161||i>=384&&i<=386;}
    private static boolean isMouth(int i){return i==13||i==14||i==61||i==291||i==78||i==308||i==82||i==312;}
    private static boolean isNose(int i){return i==1||i==4||i==5||i==6||i==19||i==94;}
}
