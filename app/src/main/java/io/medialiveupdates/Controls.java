package io.medialiveupdates;
import android.content.*;
public class Controls extends BroadcastReceiver { public void onReceive(Context c,Intent i){MediaListener.control(i.getAction());} }