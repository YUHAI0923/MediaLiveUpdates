package io.medialiveupdates;
import android.app.*; import android.os.*; import android.content.*; import android.provider.Settings; import android.widget.*;
public class MainActivity extends Activity {
 public void onCreate(Bundle b){super.onCreate(b); LinearLayout l=new LinearLayout(this); l.setOrientation(1); l.setPadding(32,48,32,32); setContentView(l);
 TextView t=new TextView(this); t.setText("媒体即时消息 v1.0.0\n请授权通知权限和通知使用权，然后播放音乐。"); l.addView(t);
 button(l,"允许通知",()->requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},1));
 button(l,"通知使用权",()->startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
 button(l,"即时消息设置",()->{try{startActivity(new Intent("android.settings.APP_NOTIFICATION_PROMOTION_SETTINGS").putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName()));}catch(Exception e){startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName()));}});
 }
 void button(LinearLayout l,String s,Runnable r){Button b=new Button(this);b.setText(s);b.setOnClickListener(v->r.run());l.addView(b);}
}