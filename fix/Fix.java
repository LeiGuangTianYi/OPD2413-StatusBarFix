/*
 * OPD2413 状态栏监视器修复
 * SPDX-License-Identifier: GPL-3.0-or-later
 * 适配对象：a709560839/StatusBarMonitor（作者 jj, GPLv3）
 */
package local.opd2413.sbmfix;

import android.os.*;
import android.util.Log;
import android.view.View;
import android.widget.TextView;
import java.io.*;
import java.lang.reflect.Method;
import java.util.*;
import de.robv.android.xposed.*;
import de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam;
import static de.robv.android.xposed.XposedHelpers.*;

public final class Fix implements IXposedHookLoadPackage {
    static final String UI="com.android.systemui", TAG="OPD2413-SBM";
    static final String COL="com.jj.statusbarmonitor.collector.PerformanceCollector";
    static final String CH="vendor.oplus.hardware.charger.ICharger";

    static final Set<Class<?>> installed=new HashSet<>();
    static ClassLoader systemLoader;
    static Object charger;
    static Method query;
    static long nextConnect;
    static int batteryLogs, gpuLogs;
    static boolean warned;
    static void warn(Throwable e) {
        if(!warned){warned=true; Log.w(TAG,"Sampling unavailable",e);}
    }
    public void handleLoadPackage(LoadPackageParam p) {
        if(!UI.equals(p.packageName)||!UI.equals(p.processName)||!"OPD2413".equals(Build.MODEL))return;
        systemLoader=p.classLoader;
        try {
            Class<?> frag=findClass("com.android.systemui.statusbar.phone.fragment.CollapsedStatusBarFragment",p.classLoader);
            findAndHookMethod(frag,"onViewCreated",View.class,Bundle.class,new XC_MethodHook(100) {
                protected void afterHookedMethod(MethodHookParam m){
                    View root=(View)m.args[0];
                    if(root!=null)root.post(new Runnable(){public void run(){attach(root,0);}});
                }
            });
            Log.i(TAG,"Waiting for StatusBar Monitor");
        } catch(Throwable t){warn(t);}
    }
    static void attach(View root,int attempt) {
        try {
            View v=root.getRootView().findViewWithTag("sbm_monitor_view");
            if(v==null) v=root.findViewWithTag("sbm_monitor_view");
            if(v==null){
                if(attempt<5)root.postDelayed(()->attach(root,attempt+1),600);
                else Log.w(TAG,"Monitor view not present");
                return;
            }
            Class<?> view=v.getClass();
            if(!view.getName().equals("com.jj.statusbarmonitor.ui.view.MonitorView")||!installed.add(view))return;
            ClassLoader loader=view.getClassLoader();
            Class<?> coll=findClass(COL,loader), data=findClass(COL+"$PerformanceData",loader);
            findAndHookMethod(coll,"collectBatteryData",data,new XC_MethodHook(){
                protected void afterHookedMethod(MethodHookParam p){
                    try{battery(p.thisObject,p.args[0]);}catch(Throwable t){warn(t);}
                }
            });
            findAndHookMethod(coll,"collectGpuData",data,new XC_MethodHook(){
                protected void beforeHookedMethod(MethodHookParam p){
                    try{gpu(p.args[0]);p.setResult(null);}catch(Throwable t){warn(t);}
                }
            });
            findAndHookMethod(view,"updateData",data,new XC_MethodHook(){
                protected void afterHookedMethod(MethodHookParam p){
                    try{render(p.thisObject,p.args[0]);}catch(Throwable t){warn(t);}
                }
            });
            Log.i(TAG,"Connected to monitor collectors");
        }catch(Throwable t){warn(t);}
    }
    static int number(String s,int fallback){
        try{return Integer.parseInt(s.trim());}catch(Exception unused){return fallback;}
    }
    static final int NA=Integer.MIN_VALUE;
    static float watts(int ma,int uv) {
        if(ma < -30000 || ma > 30000 || uv<2500000 || uv>5500000)return Float.NaN;
        // OPD2413 reports positive discharge even when plugged into a low-current USB port.
        return ma==0 ? 0f : (float)(-((double)ma)*uv/1e9);
    }
    static float readCharger() {
        long now=SystemClock.elapsedRealtime();
        if(now<nextConnect)return Float.NaN;
        try {
            if(charger==null){
                Class<?> type=Class.forName(CH,true,systemLoader);
                IBinder b=(IBinder)callStaticMethod(findClass("android.os.ServiceManager",null),"getService",CH+"/default");
                if(b==null)throw new IllegalStateException("No charger service");
                query=type.getMethod("queryChargeInfo");
                charger=Class.forName(CH+"$Stub",true,systemLoader).getMethod("asInterface",IBinder.class).invoke(null,b);
            }
            Properties props=new Properties();
            props.load(new StringReader((String)query.invoke(charger)));
            int ma=number(props.getProperty("battery_current_now"),NA);
            int uv=number(props.getProperty("battery_voltage_now"),0);
            if(batteryLogs++<5)Log.i(TAG,"ICharger "+ma+" mA "+uv+" uV -> "+watts(ma,uv)+" W");
            return watts(ma,uv);
        }catch(Throwable t){
            charger=null;nextConnect=now+30000;
            if(batteryLogs++<3)Log.w(TAG,"Using BatteryManager",t);
            return Float.NaN;
        }
    }
    static void battery(Object c,Object data){
        float w=readCharger();
        if(Float.isNaN(w)){
            BatteryManager bm=(BatteryManager)getObjectField(c,"batteryManager");
            int mv=getIntField(c,"lastBatteryVoltageMv");
            if(bm!=null&&mv>=2500&&mv<=5500)w=watts(bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW),mv*1000);
        }
        setFloatField(data,"batteryPowerW",w);
        if(!Float.isNaN(w))setBooleanField(data,"isCharging",w>0);
    }
    static int[] shared(String s,long now){
        String[] a=s.split(",");
        if(a.length!=3)return null;
        try{
            long age=now-Long.parseLong(a[0]);
            int mhz=number(a[1],-1), pct=number(a[2],-1);
            if(age>=0&&age<=4&&mhz>=0&&mhz<=3000&&pct>=0&&pct<=100)return new int[]{mhz,pct};
        }catch(NumberFormatException ignored){}
        return null;
    }
    // SystemUI can read the volatile property. Avoid shell calls and blocked sysfs reads here.
    static void gpu(Object data){
        String prop=(String)callStaticMethod(findClass("android.os.SystemProperties",null),"get","debug.sbm.gpu","");
        int[] pair=shared(prop,SystemClock.elapsedRealtime()/1000);
        int mhz=pair==null?0:pair[0];
        int pct=pair==null?-1:pair[1];
        if(gpuLogs++<8)Log.i(TAG,"KGSL "+mhz+" MHz "+pct+" %");
        setIntField(data,"gpuFreq",mhz);
        setObjectField(data,"gpuCoreUsages",pair==null?Collections.emptyList():Collections.singletonList((float)pct));
    }
    static void render(Object view,Object data){
        if(Float.isNaN(getFloatField(data,"batteryPowerW")))
            ((TextView)getObjectField(view,"batPowerText")).setText("-- W");
        TextView g=(TextView)getObjectField(view,"gpuText");
        List<?> values=(List<?>)getObjectField(data,"gpuCoreUsages");
        int mhz=getIntField(data,"gpuFreq");
        String pct=values==null||values.isEmpty()?"--":String.valueOf(Math.round(((Number)values.get(0)).floatValue()));
        String text="--".equals(pct)?"--":pct+"% "+(mhz>0?mhz+"MHz":"--MHz");
        int width=(int)Math.ceil(g.getPaint().measureText("100% 1000MHz"))+6;
        if(g.getLayoutParams()!=null && g.getLayoutParams().width<width){
            g.getLayoutParams().width=width; g.requestLayout();
        }
        g.setText(text);
    }
}

