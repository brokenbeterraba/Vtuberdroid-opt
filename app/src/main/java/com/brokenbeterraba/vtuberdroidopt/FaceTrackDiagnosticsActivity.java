package com.brokenbeterraba.vtuberdroidopt;

import android.app.Activity;
import android.graphics.Canvas;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;

/** Private foreground-only diagnostic surface; FLAG_SECURE blocks screen capture. */
public final class FaceTrackDiagnosticsActivity extends Activity {
    private final Handler handler=new Handler(Looper.getMainLooper());
    private DiagnosticView diagnosticView;
    private final Runnable refresh=new Runnable(){@Override public void run(){
        if(diagnosticView!=null) diagnosticView.invalidate(); handler.postDelayed(this,100L);
    }};
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE|WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        diagnosticView=new DiagnosticView(); setContentView(diagnosticView);
    }
    @Override protected void onResume(){super.onResume();FaceTrackDiagnostics.setEnabled(true);handler.post(refresh);}
    @Override protected void onPause(){handler.removeCallbacks(refresh);FaceTrackDiagnostics.setEnabled(false);super.onPause();}
    private final class DiagnosticView extends View{
        DiagnosticView(){super(FaceTrackDiagnosticsActivity.this);setLayerType(View.LAYER_TYPE_SOFTWARE,null);}
        @Override protected void onDraw(Canvas canvas){super.onDraw(canvas);FaceTrackDiagnostics.draw(canvas,getWidth(),getHeight());}
    }
}
