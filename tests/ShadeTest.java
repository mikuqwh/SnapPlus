import com.zeshan.securesnap.ShadeCheck;
import java.util.*;
class ShadeTest {
    static final String focus="mFocusedApp=ActivityRecord{23878 u0 sample.app/pkg.Screen t1}";
    static final String live="\nmHasSurface=true isVisible=true isOnScreen=true";
    static final String panel="3 Window{ab12 u0 NotificationShade}:\npackage=com.android.systemui \nty=NOTIFICATION_SHADE"+live;
    static final String app="5 Window{def4 u0 sample.app/pkg.Screen}:\npackage=sample.app \nty=BASE_APPLICATION\n  fl=SECURE FULLSCREEN"+live;
    static String pair(String shade,String below){
        return ShadeCheck.INSTANCE.match(focus,"ab12",List.of(shade,below,app.replace("pkg.Screen","pkg.Other")),flags->flags.contains("SECURE"));
    }
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args){
        String current=pair(panel,app);
        check(current!=null && ShadeCheck.INSTANCE.isShade(current));
        check(pair(panel,app.replace("SECURE",""))==null);
        check(pair(panel,app.replace("isVisible=true","isVisible=false"))==null);
        check(pair(panel,app.replace("u0","u10"))==null);
        check(pair(panel,app.replace("pkg.Screen","pkg.Other"))==null);
        check(pair(panel.replace("com.android.systemui","external.app"),app)==null);
        check(pair(panel.replace("NOTIFICATION_SHADE","STATUS_BAR"),app)==null);
        check(pair(panel.replace("mHasSurface=true","mHasSurface=false"),app)==null);
        check(!current.equals(pair(panel,app.replace("def4","ffff"))));
        check(!ShadeCheck.INSTANCE.refused(2000,0));
        check(!ShadeCheck.INSTANCE.refused(2000,1000));
        check(!ShadeCheck.INSTANCE.refused(2000,2900));
        check(ShadeCheck.INSTANCE.refused(2000,1995));
        check(ShadeCheck.INSTANCE.refused(2000,2030));
        System.out.println("14 shade checks passed");
    }
}