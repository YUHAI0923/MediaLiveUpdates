package io.medialiveupdates;
import android.app.*; import android.content.*; import android.media.*; import android.media.session.*; import android.os.*; import android.service.notification.*; import java.util.*;
public class MediaListener extends NotificationListenerService {
 static MediaListener instance; MediaSessionManager manager; MediaController current; NotificationManager nm; Handler handler=new Handler(Looper.getMainLooper()); List<MediaController> controllers=new ArrayList<>();
 final MediaController.Callback callback=new MediaController.Callback(){public void onPlaybackStateChanged(PlaybackState s){refresh();} public void onMetadataChanged(MediaMetadata m){refresh();} public void onSessionDestroyed(){handler.post(()->{try{sessions(manager.getActiveSessions(new ComponentName(MediaListener.this,MediaListener.class)));}catch(Exception e){}});}};
 final MediaSessionManager.OnActiveSessionsChangedListener listener=this::sessions;
 public void onListenerConnected(){instance=this; nm=getSystemService(NotificationManager.class); nm.createNotificationChannel(new NotificationChannel("media","媒体即时消息",NotificationManager.IMPORTANCE_DEFAULT)); manager=getSystemService(MediaSessionManager.class); try{manager.addOnActiveSessionsChangedListener(listener,new ComponentName(this,MediaListener.class),handler);sessions(manager.getActiveSessions(new ComponentName(this,MediaListener.class)));}catch(SecurityException e){}}
 void sessions(List<MediaController> list){for(MediaController c:controllers)c.unregisterCallback(callback);controllers=new ArrayList<>();if(list!=null)for(MediaController c:list){controllers.add(c);c.registerCallback(callback,handler);}refresh();}
 public void onListenerDisconnected(){if(manager!=null)manager.removeOnActiveSessionsChangedListener(listener);for(MediaController c:controllers)c.unregisterCallback(callback);controllers.clear();current=null;instance=null;if(nm!=null)nm.cancel(1);}
 void refresh(){current=null;for(MediaController c:controllers){PlaybackState s=c.getPlaybackState();if(s!=null&&s.getState()==PlaybackState.STATE_PLAYING&&c.getMetadata()!=null){current=c;break;}}if(current==null){nm.cancel(1);return;}
 MediaMetadata m=current.getMetadata();String title=m.getString(MediaMetadata.METADATA_KEY_TITLE);if(title==null)title="正在播放";String artist=m.getString(MediaMetadata.METADATA_KEY_ARTIST);
 Notification.Builder b=new Notification.Builder(this,"media").setSmallIcon(android.R.drawable.ic_media_play).setContentTitle(title).setContentText(artist).setShortCriticalText(title.length()>7?title.substring(0,7):title).setOngoing(true).setOnlyAlertOnce(true).setVisibility(Notification.VISIBILITY_PUBLIC).setStyle(new Notification.BigTextStyle().bigText(artist==null?title:artist));
 // Request promotion using the platform notification extras key.
 Bundle promotion = new Bundle();
 promotion.putBoolean("android.requestPromotedOngoing", true);
 b.addExtras(promotion);
 android.graphics.Bitmap art=m.getBitmap(MediaMetadata.METADATA_KEY_ART);if(art==null)art=m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);if(art!=null)b.setLargeIcon(art);
 PendingIntent launch=current.getSessionActivity();if(launch==null){Intent i=getPackageManager().getLaunchIntentForPackage(current.getPackageName());if(i!=null)launch=PendingIntent.getActivity(this,9,i,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);}if(launch!=null)b.setContentIntent(launch);
 b.addAction(action("prev","上一曲",android.R.drawable.ic_media_previous,2));b.addAction(action("pause","暂停",android.R.drawable.ic_media_pause,3));b.addAction(action("next","下一曲",android.R.drawable.ic_media_next,4));try{nm.notify(1,b.build());}catch(SecurityException e){}
 }
 Notification.Action action(String a,String label,int icon,int id){return new Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this,icon),label,PendingIntent.getBroadcast(this,id,new Intent(this,Controls.class).setAction(a),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT)).build();}
 static void control(String a){if(instance==null||instance.current==null)return;MediaController.TransportControls c=instance.current.getTransportControls();if("prev".equals(a))c.skipToPrevious();if("pause".equals(a))c.pause();if("next".equals(a))c.skipToNext();}
}