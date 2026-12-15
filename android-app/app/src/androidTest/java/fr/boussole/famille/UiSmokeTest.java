package fr.boussole.famille;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.test.ActivityInstrumentationTestCase2;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;

/** Smoke test on an isolated emulator; preview contains no device records. */
public class UiSmokeTest extends ActivityInstrumentationTestCase2<MainActivity> {
    public UiSmokeTest(){super(MainActivity.class);}
    public void testHomeAndLimitsRender() throws Exception {
        MainActivity activity=getActivity();getInstrumentation().waitForIdleSync();
        View decor=activity.getWindow().getDecorView();
        assertNotNull(find(decor,"À chacun ses repères."));
        assertNotNull(find(decor,"Associer avec le code du parent"));
        getInstrumentation().runOnMainSync(()->{
            Bitmap bitmap=Bitmap.createBitmap(decor.getWidth(),decor.getHeight(),Bitmap.Config.ARGB_8888);
            decor.draw(new Canvas(bitmap));
            try(FileOutputStream out=new FileOutputStream(new File(activity.getCacheDir(),"boussole-preview.png"))){bitmap.compress(Bitmap.CompressFormat.PNG,100,out);}catch(Exception e){throw new RuntimeException(e);}finally{bitmap.recycle();}
            View link=find(decor,"Comprendre les limites");assertNotNull(link);link.performClick();
        });
        getInstrumentation().waitForIdleSync();
        assertNotNull(find(activity.getWindow().getDecorView(),"Ce que fait cette version"));
    }
    private static View find(View v,String text){
        if(v instanceof TextView && text.contentEquals(((TextView)v).getText()))return v;
        if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++){View result=find(g.getChildAt(i),text);if(result!=null)return result;}}
        return null;
    }
}
