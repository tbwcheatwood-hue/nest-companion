package com.nest.companion;

import android.Manifest;
import android.app.*;
import android.os.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.media.*;
import java.io.*;
import android.graphics.drawable.GradientDrawable;
import android.speech.*;
import android.speech.tts.*;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import android.text.InputType;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

public class MainActivity extends Activity {
    static final int BG=0xff090d19, CARD=0xff18253a, AQUA=0xff80ffe6, TEXT=0xffedf7ff, MUTED=0xff9cb2d1;
    static final String[] PROVIDERS={"LM Studio","Ollama","Temu Borg"};
    static final String[] FACES={"Visor","Owl","Fox","Cat"};
    static final int[] PORTS={1234,11434,8080};
    final ExecutorService executor=Executors.newCachedThreadPool();
    SharedPreferences prefs; int selected=0, generation=0; ApiClient.Cancel active; boolean busy=false, listening=false, voiceReady=false, voiceEnabled=true; SpeechRecognizer speech; TextToSpeech tts; Voice defaultVoice;
    TextView status, caption, voiceButton; LinearLayout top, compose, controls; boolean focus=false; String theme="Aurora"; String faceStyle="Visor"; boolean reducedMotion=false; ApiClient.Cancel voiceRequest; MediaPlayer player; File playingFile; int voiceGeneration=0; EditText input; Button send, mic, stop; FaceView face; StringBuilder fullReply; final ArrayList<JSONObject> history = new ArrayList<>();
    final Handler handler=new Handler(Looper.getMainLooper());
    @Override public void onCreate(Bundle saved){ super.onCreate(saved); prefs=getSharedPreferences("nest",MODE_PRIVATE);selected=Math.max(0,Math.min(2,prefs.getInt("provider",0)));voiceEnabled=prefs.getBoolean("voice",true);theme=prefs.getString("theme","Aurora");faceStyle=prefs.getString("faceStyle","Visor");if(!Arrays.asList(FACES).contains(faceStyle))faceStyle="Visor";reducedMotion=prefs.getBoolean("reducedMotion",false);getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);File[] cached=getCacheDir().listFiles();if(cached!=null)for(File f:cached)if(f.getName().startsWith("nest-voice-")&&f.getName().endsWith(".wav"))f.delete(); buildUi(); initVoice(); refreshStatus(); }
    int dp(float x){return Math.round(x*getResources().getDisplayMetrics().density);}
    GradientDrawable shape(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
    TextView label(String value,int size,int color){TextView t=new TextView(this);t.setText(value);t.setTextSize(size);t.setTextColor(color);return t;}
    Button button(String text,Runnable action){Button b=new Button(this);b.setText(text);b.setAllCaps(false);b.setTextColor(TEXT);b.setTextSize(13);b.setMinHeight(dp(48));b.setPadding(dp(10),0,dp(10),0);b.setBackground(shape(CARD,14));b.setOnClickListener(v->action.run());return b;}
    LinearLayout row(){LinearLayout r=new LinearLayout(this);r.setOrientation(LinearLayout.HORIZONTAL);r.setGravity(Gravity.CENTER_VERTICAL);return r;}
    void addButton(LinearLayout r,Button b,float weight){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,dp(48),weight);p.setMargins(dp(3),dp(3),dp(3),dp(3));r.addView(b,p);}
    void buildUi(){
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(dp(14),dp(7),dp(14),dp(7));root.setBackgroundColor(BG);
        top=row();LinearLayout brand=new LinearLayout(this);brand.setOrientation(LinearLayout.VERTICAL);TextView name=label("N.E.S.T.  /  companion",19,AQUA);name.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));brand.addView(name);status=label("Choose a local provider",11,MUTED);status.setMaxLines(2);brand.addView(status);top.addView(brand,new LinearLayout.LayoutParams(0,-2,1));Button gear=button("Connect",()->settings());top.addView(gear,new LinearLayout.LayoutParams(dp(95),dp(48)));root.addView(top);
        face=new FaceView(this);face.setContentDescription("Animated companion face. Tap to react; long press for focus mode.");face.setOnLongClickListener(v->{toggleFocus();return true;});root.addView(face,new LinearLayout.LayoutParams(-1,0,1));
        caption=label("Hey there. I’m N.E.S.T.\nReady when you are.",16,TEXT);caption.setPadding(dp(12),dp(8),dp(12),dp(8));caption.setGravity(Gravity.CENTER);caption.setMaxLines(3);caption.setMinHeight(dp(52));caption.setEllipsize(android.text.TextUtils.TruncateAt.END);caption.setBackground(shape(0xff0c2030,16));root.addView(caption,new LinearLayout.LayoutParams(-1,-2));
        compose=row();input=new EditText(this);input.setTextColor(TEXT);input.setHintTextColor(MUTED);input.setHint("Talk to N.E.S.T…");input.setSingleLine(false);input.setMaxLines(2);input.setTextSize(15);input.setPadding(dp(12),dp(8),dp(12),dp(8));input.setBackground(shape(CARD,16));input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);LinearLayout.LayoutParams i=new LinearLayout.LayoutParams(0,dp(52),1);i.setMargins(0,dp(6),dp(5),dp(4));compose.addView(input,i);send=button("Send",()->{String s=input.getText().toString().trim();if(!s.isEmpty()){send(s);}});send.setTextColor(BG);send.setBackground(shape(AQUA,14));compose.addView(send,new LinearLayout.LayoutParams(dp(78),dp(48)));root.addView(compose);
        controls=row();mic=button("🎙 Talk",()->listen());stop=button("Stop",()->stopAll(true));Button transcript=button("History",()->showHistory());Button voice=button("Voice / style",()->voiceSettings());voiceButton=voice;addButton(controls,mic,1);addButton(controls,stop,1);addButton(controls,transcript,1);addButton(controls,voice,1);root.addView(controls);setContentView(root);
    }
    String baseDefault(int p){return "http://192.168.1.100:"+PORTS[p]+"/v1";}
    String base(int p){return prefs.getString("base"+p,baseDefault(p));}
    String model(int p){return prefs.getString("model"+p,"");}
    String token(int p)throws Exception{return SecretStore.load(prefs,"key"+p);}
    boolean stream(int p){return prefs.getBoolean("stream"+p,true);}
    void refreshStatus(){status.setText(PROVIDERS[selected]+"  ·  "+(model(selected).isEmpty()?"not configured":model(selected)));}
    void alert(String title,String s){new AlertDialog.Builder(this).setTitle(title).setMessage(s).setPositiveButton("OK",null).show();}
    void state(String s){face.mode=s;face.invalidate();}
    void initVoice(){tts=new TextToSpeech(this,result->{if(result!=TextToSpeech.SUCCESS)return;try { Set<Voice> all=tts.getVoices();Voice best=null;if(all!=null)for(Voice v:all){if(v.getLocale().getLanguage().equals(Locale.ENGLISH.getLanguage())&&!v.isNetworkConnectionRequired()&&(best==null||v.getQuality()>best.getQuality()))best=v;}if(best!=null){defaultVoice=best;voiceReady=tts.setVoice(best)==TextToSpeech.SUCCESS;if(voiceReady){tts.setSpeechRate(0.95f);tts.setPitch(1.03f);}}}catch(Exception ignored){voiceReady=false;} });
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener(){public void onStart(String id){handler.post(()->{if(id.equals("voice-"+voiceGeneration)&&!busy&&!listening)state("speaking");});}public void onDone(String id){handler.post(()->{if(id.equals("voice-"+voiceGeneration)&&!busy&&!listening)state("idle");});}public void onError(String id){handler.post(()->{if(id.equals("voice-"+voiceGeneration)&&!busy&&!listening)state("idle");});}});
    }
    void toggleFocus(){focus=!focus;top.setVisibility(focus?View.GONE:View.VISIBLE);compose.setVisibility(focus?View.GONE:View.VISIBLE);controls.setVisibility(focus?View.GONE:View.VISIBLE);caption.setVisibility(focus?View.GONE:View.VISIBLE);getWindow().getDecorView().setSystemUiVisibility(focus?(View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY):0);face.invalidate();}
    @Override public void onBackPressed(){if(focus){toggleFocus();return;}super.onBackPressed();}
    void stopVoice(){voiceGeneration++;if(voiceRequest!=null){voiceRequest.cancel();voiceRequest=null;}if(player!=null){try{player.release();}catch(Exception ignored){}player=null;}if(playingFile!=null){playingFile.delete();playingFile=null;}if(tts!=null)tts.stop();}
    String naturalVoiceText(String text){return text.replaceAll("https?://\\S+","link").replaceAll("[*_`#]", "").trim();}
    void speak(String text){
        if(!voiceEnabled)return;String safe=naturalVoiceText(text);if(safe.isEmpty())return;
        if(prefs.getString("voiceMode","Android").equals("Neural LAN")){try{playNeural(safe,prefs.getString("voiceBase",""),SecretStore.load(prefs,"voiceKey"),prefs.getString("neuralVoice","af_heart"),prefs.getFloat("pace",1f),false);}catch(Exception e){caption.setText("Neural voice not configured. Open Voice / style.");state("error");}return;}
        systemSpeak(safe,prefs.getFloat("pace",.96f),prefs.getFloat("pitch",1.04f),prefs.getString("systemVoice",""));
    }
    void systemSpeak(String text,float pace,float pitch,String voiceName){if(tts==null||!voiceReady){Toast.makeText(this,"No offline English TTS voice installed.",Toast.LENGTH_LONG).show();return;}stopVoice();try{Voice chosen=defaultVoice;for(Voice v:tts.getVoices())if(v.getName().equals(voiceName)&&!v.isNetworkConnectionRequired()){chosen=v;break;}if(chosen==null||tts.setVoice(chosen)!=TextToSpeech.SUCCESS){Toast.makeText(this,"Offline voice unavailable",Toast.LENGTH_LONG).show();return;}tts.setSpeechRate(pace);tts.setPitch(pitch);tts.speak(text.substring(0,Math.min(text.length(),Math.min(3900,TextToSpeech.getMaxSpeechInputLength()))),TextToSpeech.QUEUE_FLUSH,null,"voice-"+voiceGeneration);}catch(Exception e){Toast.makeText(this,"Offline voice unavailable",Toast.LENGTH_SHORT).show();}}
    void playNeural(String text,String base,String key,String voice,float speed,boolean preview){
        stopVoice();final int seq=++voiceGeneration;ApiClient.Cancel cancel=new ApiClient.Cancel();voiceRequest=cancel;state("voicing");
        final String safe=text.substring(0,Math.min(3900,text.length()));
        executor.execute(()->{File f=null;try{byte[] wav=new ApiClient(base,key).speech(safe,voice,speed,cancel);f=File.createTempFile("nest-voice-",".wav",getCacheDir());try(FileOutputStream out=new FileOutputStream(f)){out.write(wav);}final File file=f;handler.post(()->{if(seq!=voiceGeneration){file.delete();return;}voiceRequest=null;playingFile=file;try{MediaPlayer m=new MediaPlayer();player=m;m.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());m.setDataSource(file.getAbsolutePath());m.setOnPreparedListener(p->{if(seq==voiceGeneration&&p==player){state("speaking");p.start();}});m.setOnCompletionListener(p->{if(seq==voiceGeneration){stopVoice();state("idle");}});m.setOnErrorListener((p,w,e)->{if(seq==voiceGeneration){stopVoice();state("error");Toast.makeText(this,"Local WAV playback failed",Toast.LENGTH_LONG).show();}return true;});m.prepareAsync();}catch(Exception e){stopVoice();state("error");Toast.makeText(this,"Could not play local voice",Toast.LENGTH_LONG).show();}});}catch(Exception e){if(f!=null)f.delete();handler.post(()->{if(seq==voiceGeneration){voiceRequest=null;state("error");Toast.makeText(this,"Neural voice: "+humanError(e),Toast.LENGTH_LONG).show();}});}});
    }
    private Spinner picker(LinearLayout parent,String title,String[] options,String value){TextView l=label(title,13,MUTED);l.setPadding(0,dp(9),0,0);parent.addView(l);Spinner spin=new Spinner(this);spin.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,options));int idx=Arrays.asList(options).indexOf(value);spin.setSelection(Math.max(0,idx));parent.addView(spin);return spin;}
    private SeekBar slider(LinearLayout panel,String title,int max,int current){TextView l=label(title+" · "+String.format(Locale.US,"%.2f",.7+current*.01),13,MUTED);panel.addView(l);SeekBar bar=new SeekBar(this);bar.setMax(max);bar.setProgress(current);panel.addView(bar);bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onProgressChanged(SeekBar b,int n,boolean from){l.setText(title+" · "+String.format(Locale.US,"%.2f",.7+n*.01));}public void onStartTrackingTouch(SeekBar b){}public void onStopTrackingTouch(SeekBar b){}});return bar;}
    void voiceSettings(){if(busy||listening)stopAll(false);stopVoice();ScrollView sc=new ScrollView(this);LinearLayout panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);panel.setPadding(dp(20),dp(6),dp(20),dp(12));sc.addView(panel);
        panel.addView(label("Make N.E.S.T. your own. Neural LAN sends only text to your selected private speech server. It never silently switches to a cloud voice.",14,TEXT));
        CheckBox enabled=new CheckBox(this);enabled.setText("Speak responses");enabled.setChecked(voiceEnabled);panel.addView(enabled);
        Spinner style=picker(panel,"Face palette",new String[]{"Aurora","Ember","Moonstone","Orchid"},theme);
        Spinner facePick=picker(panel,"Face style",FACES,faceStyle);
        CheckBox motion=new CheckBox(this);motion.setText("Reduced motion");motion.setChecked(reducedMotion);panel.addView(motion);
        Spinner mode=picker(panel,"Voice engine",new String[]{"Android","Neural LAN"},prefs.getString("voiceMode","Android"));
        ArrayList<String> names=new ArrayList<>();names.add("Default offline English");if(tts!=null&&voiceReady&&tts.getVoices()!=null)for(Voice v:tts.getVoices())if(!v.isNetworkConnectionRequired()&&v.getLocale().getLanguage().equals("en"))names.add(v.getName());Spinner sys=picker(panel,"Android offline voice",names.toArray(new String[0]),prefs.getString("systemVoice",""));
        EditText base=field(panel,"Neural speech base URL",prefs.getString("voiceBase","http://192.168.1.100:8880/v1"),false), token=field(panel,"Speech server token (separate from chat)","",true);try{token.setText(SecretStore.load(prefs,"voiceKey"));}catch(Exception ignored){}
        Spinner neural=picker(panel,"Kokoro voice",new String[]{"af_heart","af_bella","af_sarah","am_michael","am_adam","bf_emma","bm_george"},prefs.getString("neuralVoice","af_heart"));
        SeekBar pace=slider(panel,"Speaking pace",60,Math.round((prefs.getFloat("pace",1f)-.7f)*100)),pitch=slider(panel,"Android pitch",60,Math.round((prefs.getFloat("pitch",1.04f)-.7f)*100));
        panel.addView(button("Preview selected voice",()->{String phrase="Hey! I'm N.E.S.T. It's good to see you. Let's make something amazing together.";float rate=.7f+pace.getProgress()*.01f;if(mode.getSelectedItem().toString().equals("Neural LAN"))playNeural(phrase,base.getText().toString(),token.getText().toString(),neural.getSelectedItem().toString(),rate,true);else systemSpeak(phrase,rate,.7f+pitch.getProgress()*.01f,sys.getSelectedItemPosition()==0?"":sys.getSelectedItem().toString());}));
        panel.addView(label("Long press the animated face to enter or leave full-screen Focus mode.",12,MUTED));
        AlertDialog d=new AlertDialog.Builder(this).setTitle("Personality studio").setView(sc).setNegativeButton("Cancel",(x,w)->stopVoice()).setPositiveButton("Save",null).create();d.setOnDismissListener(x->{stopVoice();state("idle");});d.setOnShowListener(x->d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{try{SecretStore.save(prefs,"voiceKey",token.getText().toString());voiceEnabled=enabled.isChecked();theme=style.getSelectedItem().toString();faceStyle=facePick.getSelectedItem().toString();reducedMotion=motion.isChecked();prefs.edit().putBoolean("voice",voiceEnabled).putString("theme",theme).putString("faceStyle",faceStyle).putBoolean("reducedMotion",reducedMotion).putString("voiceMode",mode.getSelectedItem().toString()).putString("voiceBase",base.getText().toString()).putString("systemVoice",sys.getSelectedItemPosition()==0?"":sys.getSelectedItem().toString()).putString("neuralVoice",neural.getSelectedItem().toString()).putFloat("pace",.7f+pace.getProgress()*.01f).putFloat("pitch",.7f+pitch.getProgress()*.01f).apply();d.dismiss();face.invalidate();}catch(Exception e){Toast.makeText(this,"Could not store speech token securely",Toast.LENGTH_LONG).show();}}));d.show();
    }
    void send(String text){
        if(busy){Toast.makeText(this,"Stop the current response first",Toast.LENGTH_SHORT).show();return;}
        if(model(selected).trim().isEmpty()){settings();return;}
        if(text.length()>4000){alert("Message too long","Use fewer than 4,000 characters.");return;}
        stopVoice();if(speech!=null)speech.cancel();listening=false;
        final int p=selected, id=++generation;final String url=base(p), m=model(p);final boolean s=stream(p);final ApiClient.Cancel cancel=new ApiClient.Cancel();active=cancel;
        JSONArray messages=new JSONArray();try{messages.put(new JSONObject().put("role","system").put("content","You are N.E.S.T., a warm, expressive, curious private desk companion. Speak naturally in short conversational sentences, use contractions, avoid robotic boilerplate, long lists, or markdown unless asked. Be honest. Never claim you used tools, sensors, or saw the room; you have only the conversation supplied. No tool execution is available in this version."));int chars=0;ArrayList<JSONObject> recent=new ArrayList<>();for(int j=history.size()-1;j>=0&&recent.size()<12;j--){JSONObject h=history.get(j);chars+=h.optString("content").length();if(chars>12000)break;recent.add(0,h);}for(JSONObject h:recent)messages.put(h);messages.put(new JSONObject().put("role","user").put("content",text));}catch(Exception e){alert("Error","Could not prepare the conversation.");return;}
        busy=true;send.setEnabled(false);state("thinking");caption.setText("Thinking with "+PROVIDERS[p]+"…");input.setText("");((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(input.getWindowToken(),0);fullReply=new StringBuilder();
        executor.execute(()->{try{String result=new ApiClient(url,token(p)).chat(m,messages,s,512,cancel,d->handler.post(()->{if(generation==id&&busy){fullReply.append(d);caption.setText(fullReply);state("thinking");}}));handler.post(()->{if(generation!=id)return;busy=false;active=null;send.setEnabled(true);try{history.add(new JSONObject().put("role","user").put("content",text));history.add(new JSONObject().put("role","assistant").put("content",result));while(history.size()>60){history.remove(0);history.remove(0);}}catch(Exception ignored){}caption.setText(result);state("idle");speak(result);});}catch(Exception e){handler.post(()->{if(generation!=id)return;busy=false;active=null;send.setEnabled(true);state("error");caption.setText("Connection problem: "+humanError(e));if(input.getText().toString().isEmpty())input.setText(text);});}});
    }
    String humanError(Exception e){if(e instanceof java.net.ConnectException)return "Server refused connection. Is it reachable on the LAN or Tailscale?";if(e instanceof java.io.IOException&&e.getMessage()!=null&&e.getMessage().contains("CLEARTEXT"))return "Android blocks unencrypted HTTP to this host. Add the desktop IP to network_security_config.xml, or use HTTPS.";if(e instanceof java.net.SocketTimeoutException)return "Request timed out. Check the server and loaded model.";if(e instanceof java.net.UnknownHostException)return "Host not found.";if(e instanceof java.io.IOException){String m=e.getMessage();return m==null?"Network error":m.substring(0,Math.min(m.length(),220));}if(e instanceof org.json.JSONException)return "Unexpected response from the model server.";return "Request failed. Check the saved profile and token.";}
    void stopAll(boolean show){boolean was=busy||listening||voiceRequest!=null||player!=null;++generation;if(active!=null){active.cancel();active=null;}busy=false;send.setEnabled(true);if(speech!=null)speech.cancel();listening=false;stopVoice();state("idle");if(show&&was)caption.setText("Stopped. You can start a new message.");}
    void listen(){if(busy){Toast.makeText(this,"Stop the current reply first",Toast.LENGTH_SHORT).show();return;}if(Build.VERSION.SDK_INT<31||!SpeechRecognizer.isOnDeviceRecognitionAvailable(this)){alert("Offline speech unavailable","This phone does not currently expose an on-device speech recognizer. Install and enable a supported offline recognition service, or type a message. N.E.S.T. will not fall back to cloud speech.");return;}if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},42);return;}stopVoice();if(speech!=null)speech.destroy();speech=SpeechRecognizer.createOnDeviceSpeechRecognizer(this);final int id=++generation;listening=true;state("listening");caption.setText("Listening on-device…");speech.setRecognitionListener(new RecognitionListener(){public void onReadyForSpeech(Bundle b){}public void onBeginningOfSpeech(){}public void onRmsChanged(float rms){}public void onBufferReceived(byte[] b){}public void onEndOfSpeech(){}public void onError(int error){if(id!=generation)return;listening=false;state("idle");caption.setText("Offline recognition ended ("+error+"). Try again or type.");}public void onResults(Bundle b){if(id!=generation)return;listening=false;state("idle");ArrayList<String> r=b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);if(r!=null&&!r.isEmpty()){input.setText(r.get(0));caption.setText("Review your words and tap Send.");}else caption.setText("No words recognized.");}public void onPartialResults(Bundle b){}public void onEvent(int e,Bundle b){}});Intent i=new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);i.putExtra(RecognizerIntent.EXTRA_LANGUAGE,"en-US");i.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,true);try{speech.startListening(i);}catch(Exception e){listening=false;state("idle");alert("Speech unavailable","Unable to start offline recognition.");}}
    @Override public void onRequestPermissionsResult(int request,String[] perms,int[] results){super.onRequestPermissionsResult(request,perms,results);if(request==42&&results.length>0&&results[0]==PackageManager.PERMISSION_GRANTED)listen();}
    void showHistory(){StringBuilder b=new StringBuilder();for(JSONObject h:history){b.append(h.optString("role").equals("user")?"YOU\n":"N.E.S.T.\n").append(h.optString("content")).append("\n\n");}if(b.length()==0)b.append("No completed messages yet. Conversation stays in memory until you close the app or change profiles.");new AlertDialog.Builder(this).setTitle("Session history · "+PROVIDERS[selected]).setMessage(b.toString()).setNegativeButton("Close",null).setNeutralButton("Clear",(d,w)->{stopAll(false);history.clear();caption.setText("New conversation.");}).show();}
    private EditText field(LinearLayout parent,String label,String val,boolean secret){TextView t=this.label(label,13,MUTED);t.setPadding(0,dp(10),0,0);parent.addView(t);EditText e=new EditText(this);e.setText(val);e.setSingleLine(true);e.setTextColor(TEXT);e.setTextSize(15);e.setInputType(secret?InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD:InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);parent.addView(e,new LinearLayout.LayoutParams(-1,-2));return e;}
    void settings(){
        if(busy||listening)stopAll(false);stopVoice();
        ScrollView sc=new ScrollView(this);LinearLayout panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);panel.setPadding(dp(20),dp(8),dp(20),dp(8));sc.addView(panel);
        TextView note=label("Private LAN / Tailscale only. Confirm the server address. Choose a model hosted locally; no automatic provider fallback.",13,TEXT);panel.addView(note);
        Spinner provider=new Spinner(this);ArrayAdapter<String> a=new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,PROVIDERS);provider.setAdapter(a);provider.setSelection(selected);panel.addView(provider);
        final EditText url=field(panel,"Base URL",base(selected),false), key=field(panel,"API token (Temu Borg requires gateway key)","",true), mod=field(panel,"Exact model ID",model(selected),false);
        CheckBox streaming=new CheckBox(this);streaming.setText("Streaming responses");streaming.setTextColor(TEXT);streaming.setChecked(stream(selected));panel.addView(streaming);
        TextView feedback=label("Test the server before saving. HTTPS or Tailscale is recommended for tokens. HTTP on ordinary Wi-Fi is unencrypted.",12,MUTED);feedback.setPadding(0,dp(8),0,dp(8));panel.addView(feedback);
        final ApiClient.Cancel[] test={null};final int[] testId={0};final int[] p={selected};try{key.setText(token(p[0]));}catch(Exception e){feedback.setText("Saved token unavailable. Re-enter it.");}
        provider.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){public void onItemSelected(AdapterView<?> v,View view,int position,long id){if(p[0]==position)return;testId[0]++;if(test[0]!=null)test[0].cancel();p[0]=position;url.setText(base(position));mod.setText(model(position));streaming.setChecked(stream(position));try{key.setText(token(position));}catch(Exception e){key.setText("");}feedback.setText("Profile selected. Discover models or enter a model ID.");}public void onNothingSelected(AdapterView<?> v){}});
        LinearLayout buttons=row();addButton(buttons,button("Find models",()->{if(test[0]!=null)test[0].cancel();final int seq=++testId[0];final ApiClient.Cancel c=new ApiClient.Cancel();test[0]=c;final String u=url.getText().toString(),k=key.getText().toString();feedback.setText("Querying the actual server…");executor.execute(()->{try{List<String> list=new ApiClient(u,k).models(c);handler.post(()->{if(seq!=testId[0])return;if(list.isEmpty()){feedback.setText("Server responded, but returned no model IDs.");return;}feedback.setText("Server returned "+list.size()+" model IDs. Inference not tested.");new AlertDialog.Builder(this).setTitle("Choose a model hosted locally").setItems(list.toArray(new String[0]),(d,n)->{if(seq==testId[0])mod.setText(list.get(n));}).setNegativeButton("Cancel",null).show();});}catch(Exception e){handler.post(()->{if(seq==testId[0])feedback.setText(humanError(e));});}});}),1);
        addButton(buttons,button("Test chat",()->{if(test[0]!=null)test[0].cancel();final int seq=++testId[0];final ApiClient.Cancel c=new ApiClient.Cancel();test[0]=c;final String u=url.getText().toString(),k=key.getText().toString(),m=mod.getText().toString();final boolean s=streaming.isChecked();feedback.setText("Sending a real test request…");executor.execute(()->{try{JSONArray msg=new JSONArray().put(new JSONObject().put("role","user").put("content","Reply with a short greeting."));String answer=new ApiClient(u,k).chat(m,msg,s,80,c,null);handler.post(()->{if(seq==testId[0])feedback.setText("Inference verified: "+answer.substring(0,Math.min(answer.length(),150)));});}catch(Exception e){handler.post(()->{if(seq==testId[0])feedback.setText(humanError(e));});}});}),1);panel.addView(buttons);
        AlertDialog d=new AlertDialog.Builder(this).setTitle("Local connections").setView(sc).setNegativeButton("Cancel",null).setPositiveButton("Save & select",null).create();
        d.setOnDismissListener(x->{testId[0]++;if(test[0]!=null)test[0].cancel();});d.setOnShowListener(x->d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{String u=url.getText().toString().trim(),m=mod.getText().toString().trim(),k=key.getText().toString();if(u.isEmpty()||m.isEmpty()){feedback.setText("Enter the server URL and a model ID.");return;}try{SecretStore.save(prefs,"key"+p[0],k);prefs.edit().putString("base"+p[0],u).putString("model"+p[0],m).putBoolean("stream"+p[0],streaming.isChecked()).putInt("provider",p[0]).apply();selected=p[0];history.clear();stopAll(false);refreshStatus();caption.setText("Selected "+PROVIDERS[selected]+". Send a message to connect.");d.dismiss();}catch(Exception e){feedback.setText("Could not save token securely. No plaintext token was saved.");}}));d.show();
    }
    @Override protected void onStop(){super.onStop();stopAll(false);}
    @Override protected void onDestroy(){stopAll(false);if(speech!=null)speech.destroy();if(tts!=null)tts.shutdown();executor.shutdownNow();super.onDestroy();}
    class FaceView extends View {
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);String mode="idle";long origin=SystemClock.uptimeMillis(),touched=0;float gx=0,gy=0;float targetX=0,targetY=0;
        Canvas c;float x,y,u,t;int hue;boolean happy,talk,listen,think;float blink=1;
        FaceView(Context v){super(v);setClickable(true);setOnClickListener(w->{touched=SystemClock.uptimeMillis();invalidate();});}
        @Override public boolean onTouchEvent(android.view.MotionEvent e){if(e.getAction()==MotionEvent.ACTION_DOWN||e.getAction()==MotionEvent.ACTION_MOVE){targetX=Math.max(-1,Math.min(1,(e.getX()-getWidth()/2f)/(getWidth()/2f)));targetY=Math.max(-1,Math.min(1,(e.getY()-getHeight()/2f)/(getHeight()/2f)));touched=SystemClock.uptimeMillis();invalidate();}return super.onTouchEvent(e);}
        int tint(int col,int alpha){return (col&0xffffff)|(alpha<<24);}
        void fill(Canvas cv,int color,RectF r,float rr){paint.setShader(null);paint.setStyle(Paint.Style.FILL);paint.setColor(color);cv.drawRoundRect(r,rr,rr,paint);}
        void stroke(Canvas cv,int color,float sw){paint.setShader(null);paint.setColor(color);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(sw);paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeJoin(Paint.Join.ROUND);}
        float sin(float v){return (float)Math.sin(v);}
        float clamp(float v,float lo,float hi){return Math.max(lo,Math.min(hi,v));}

        // Shared backdrop: glow, drifting stars, rings and a status arc.
        void drawBackdrop(float w,float h,float cx,float cy,float sc,float time){
            paint.setStyle(Paint.Style.FILL);paint.setShader(new RadialGradient(cx,cy,sc*2.7f,new int[]{tint(hue,70),0xff162237,0xff090d19},new float[]{0,.56f,1},Shader.TileMode.CLAMP));c.drawRect(0,0,w,h,paint);paint.setShader(null);
            for(int i=0;i<42;i++){float px=(float)((i*.381966+0.13)%1)*w,py=(float)((i*.618034+0.17)%1)*h;float twinkle=.6f+.4f*sin(t*.8f+i*1.7f);paint.setColor(tint(hue,(int)(32+twinkle*65)));c.drawCircle(px,py,dp(i%7==0?1.8f:.75f),paint);}
            for(int i=0;i<3;i++){float r=sc*(1.07f+i*.13f);float pulse=think||listen?.018f*sin(t*3+i):0;stroke(c,tint(hue,36+i*8),dp(1));c.drawOval(cx-r*1.43f-pulse*sc,cy-r*.94f,cx+r*1.43f+pulse*sc,cy+r*.94f,paint);}
            if(think||listen){stroke(c,tint(hue,160),dp(2));RectF arc=new RectF(cx-sc*1.62f,cy-sc*1.09f,cx+sc*1.62f,cy+sc*1.09f);c.drawArc(arc,time*42,think?75:150,false,paint);}
        }
        void drawShadow(RectF shell){
            paint.setStyle(Paint.Style.FILL);paint.setShader(new RadialGradient(x,y+u*.80f,u*1.45f,new int[]{0x99000000,0x00000000},null,Shader.TileMode.CLAMP));c.drawOval(x-u*1.65f,y-u*.3f,x+u*1.65f,y+u*1.55f,paint);paint.setShader(null);
        }
        // Small equalizer bars that react to state, not to measured audio.
        void drawIndicator(){
            if(!(talk||listen||think))return;
            paint.setStyle(Paint.Style.FILL);for(int i=-3;i<=3;i++){float amp=u*(.028f+.055f*Math.abs(sin(t*5+i*.9f)));float px=x+i*u*.079f,py=y+u*1.12f;paint.setColor(tint(hue,160));c.drawRoundRect(px-u*.017f,py-amp,px+u*.017f,py+amp,u*.02f,u*.02f,paint);}
        }
        void drawMouth(){
            float my=y+u*.50f;stroke(c,hue,u*.048f);
            if(talk){float amp=reducedMotion?u*.10f:u*(.08f+.095f*Math.abs(sin(t*9)));RectF mouth=new RectF(x-u*.21f,my-amp,x+u*.21f,my+amp);paint.setStyle(Paint.Style.FILL);paint.setColor(0xff091525);c.drawOval(mouth,paint);stroke(c,hue,u*.036f);c.drawOval(mouth,paint);}
            else{Path mouth=new Path();mouth.moveTo(x-u*.20f,my);mouth.quadTo(x,my+(mode.equals("error")?-.14f:happy?.19f:.11f)*u,x+u*.20f,my);c.drawPath(mouth,paint);}
        }

        @Override protected void onDraw(Canvas canvas){
            super.onDraw(canvas);float w=getWidth(),h=getHeight();if(w<=0||h<=0)return;
            float time=(SystemClock.uptimeMillis()-origin)/1000f,tt=reducedMotion?0:time;
            float cx=w/2,cy=h*.47f,sc=Math.min(w/3.8f,h/2.65f);if(sc<3)return;
            int base=theme.equals("Ember")?0xffffb16f:theme.equals("Moonstone")?0xffa7d8ff:theme.equals("Orchid")?0xffd6a9ff:0xff76f5da;
            int hc=mode.equals("error")?0xffff977e:mode.equals("thinking")?0xffad9dff:mode.equals("listening")?0xffffd18d:mode.equals("voicing")?0xffb8aaff:base;
            boolean hp=SystemClock.uptimeMillis()-touched<1800;boolean tk=mode.equals("speaking");boolean ls=mode.equals("listening");boolean th=mode.equals("thinking")||mode.equals("voicing");
            this.c=canvas;this.t=tt;this.hue=hc;this.happy=hp;this.talk=tk;this.listen=ls;this.think=th;
            drawBackdrop(w,h,cx,cy,sc,time);
            this.x=cx;this.y=cy+sin(tt*1.7f)*sc*.028f;this.u=sc;
            float phase=tt%5.4f;this.blink=!reducedMotion&&phase>5.16f?clamp((float)Math.abs((phase-5.28f)/.12f),.08f,1f):1f;
            if(!hp){targetX=reducedMotion?0:sin(tt*.42f)*.30f;targetY=reducedMotion?0:sin(tt*.64f)*.15f;}
            gx+=(targetX-gx)*.13f;gy+=(targetY-gy)*.13f;
            String style=faceStyle;
            if("Owl".equals(style))drawOwl();else if("Fox".equals(style))drawFox();else if("Cat".equals(style))drawCat();else drawVisor();
            drawIndicator();
            String text=mode.equals("thinking")?"THINKING":mode.equals("voicing")?"PREPARING LOCAL VOICE":ls?"LISTENING  /  ON DEVICE":tk?"SPEAKING":mode.equals("error")?"CONNECTION NEEDS ATTENTION":hp?"HELLO, FRIEND":"AT YOUR SIDE";
            paint.setShader(null);paint.setStyle(Paint.Style.FILL);paint.setColor(tint(hc,220));paint.setTextAlign(Paint.Align.CENTER);paint.setTypeface(Typeface.create("sans-serif-medium",0));paint.setTextSize(dp(11));canvas.drawText(text,cx,Math.max(dp(16),h-dp(14)),paint);
            if(isShown())postInvalidateDelayed(reducedMotion?120:33);
        }

        // Style 1: the original rounded visor robot.
        void drawVisor(){
            drawShadow(null);
            RectF shell=new RectF(x-u*1.35f,y-u*.90f,x+u*1.35f,y+u*.90f);
            paint.setStyle(Paint.Style.FILL);paint.setShader(new LinearGradient(x,shell.top,x,shell.bottom,new int[]{0xff6b7e9b,0xff233044,0xff121a2a},new float[]{0,.25f,1},Shader.TileMode.CLAMP));c.drawRoundRect(shell,u*.55f,u*.55f,paint);paint.setShader(null);
            RectF rim=new RectF(shell);rim.inset(u*.045f,u*.045f);stroke(c,tint(hue,110),dp(1.4f));c.drawRoundRect(rim,u*.52f,u*.52f,paint);
            RectF visor=new RectF(shell);visor.inset(u*.085f,u*.085f);paint.setStyle(Paint.Style.FILL);paint.setShader(new LinearGradient(x,visor.top,x,visor.bottom,0xff152233,0xff050914,Shader.TileMode.CLAMP));c.drawRoundRect(visor,u*.49f,u*.49f,paint);paint.setShader(null);
            paint.setShader(new RadialGradient(x,y-u*.3f,u*1.3f,new int[]{tint(hue,32),0},null,Shader.TileMode.CLAMP));c.drawRoundRect(visor,u*.49f,u*.49f,paint);paint.setShader(null);stroke(c,0x408badd3,dp(1));c.drawRoundRect(visor,u*.49f,u*.49f,paint);
            stroke(c,0x508da9ce,dp(2));c.drawArc(new RectF(shell.left+u*.18f,shell.top+u*.09f,shell.right-u*.18f,shell.bottom-u*.09f),205,65,false,paint);
            paint.setStyle(Paint.Style.FILL);for(int i=-1;i<=1;i++){paint.setColor(tint(hue,i==0?170:60));c.drawCircle(x+i*u*.09f,shell.top+u*.12f,u*.025f,paint);}
            float ew=u*.36f,eh=u*(listen?.48f:think?.40f:.45f)*blink;
            for(int side=-1;side<=1;side+=2){float ex=x+side*u*.58f,ey=y-u*.11f;RectF eye=new RectF(ex-ew,ey-eh,ex+ew,ey+eh);float rounding=u*.28f;
                stroke(c,tint(hue,happy?220:120),u*.037f);RectF brow=new RectF(ex-ew*.85f,ey-u*.60f,ex+ew*.85f,ey-u*.35f);c.drawArc(brow,205+side*(think?12:0),130,false,paint);
                paint.setStyle(Paint.Style.FILL);for(int gl=3;gl>0;gl--){paint.setColor(tint(hue,14+gl*5));float sp=u*.026f*gl;RectF glow=new RectF(eye.left-sp,eye.top-sp,eye.right+sp,eye.bottom+sp);c.drawRoundRect(glow,rounding,Math.min(rounding,eh+sp),paint);}
                paint.setShader(new LinearGradient(ex,eye.top,ex,eye.bottom,new int[]{0xffeefeff,hue,tint(hue,220)},new float[]{0,.45f,1},Shader.TileMode.CLAMP));c.drawRoundRect(eye,rounding,Math.min(rounding,eh),paint);paint.setShader(null);
                if(blink>.48f){Path clip=new Path();clip.addRoundRect(eye,rounding,Math.min(rounding,eh),Path.Direction.CW);c.save();c.clipPath(clip);
                    float px=ex+gx*u*.115f+(think?side*u*.02f:0),py=ey+gy*u*.1f;paint.setShader(new RadialGradient(px,py,u*.24f,new int[]{0xff152d43,0xff0c2638,0xff346a7b},null,Shader.TileMode.CLAMP));c.drawCircle(px,py,u*.24f,paint);paint.setShader(null);paint.setColor(0xff060c18);c.drawCircle(px,py,u*.147f,paint);paint.setColor(0xffefffff);c.drawCircle(px-u*.074f,py-u*.082f,u*.063f,paint);paint.setColor(0x90ffffff);c.drawCircle(px+u*.085f,py+u*.06f,u*.026f,paint);c.restore();}
                paint.setShader(new RadialGradient(ex+side*u*.15f,ey+u*.42f,u*.23f,new int[]{tint(hue,happy?116:39),0},null,Shader.TileMode.CLAMP));c.drawCircle(ex+side*u*.15f,ey+u*.42f,u*.23f,paint);paint.setShader(null);
            }
            drawMouth();
        }

        // Style 2: wide-eyed owl with ear tufts and a glowing facial disc.
        void drawOwl(){
            drawShadow(null);
            for(int side=-1;side<=1;side+=2){
                Path tuft=new Path();tuft.moveTo(x+side*u*1.16f,y-u*.60f);tuft.lineTo(x+side*u*1.52f,y-u*1.36f);tuft.lineTo(x+side*u*.52f,y-u*.90f);tuft.close();
                paint.setStyle(Paint.Style.FILL);paint.setShader(new LinearGradient(x+side*u*1.2f,y-u*1.36f,x+side*u*.9f,y-u*.60f,new int[]{0xff42536f,0xff18233a},null,Shader.TileMode.CLAMP));c.drawPath(tuft,paint);paint.setShader(null);
                stroke(c,tint(hue,120),dp(1.4f));c.drawPath(tuft,paint);
                Path inner=new Path();inner.moveTo(x+side*u*1.18f,y-u*.78f);inner.lineTo(x+side*u*1.36f,y-u*1.20f);inner.lineTo(x+side*u*.80f,y-u*.90f);inner.close();
                paint.setStyle(Paint.Style.FILL);paint.setColor(tint(hue,80));c.drawPath(inner,paint);
            }
            RectF head=new RectF(x-u*1.32f,y-u*.92f,x+u*1.32f,y+u*.95f);
            paint.setStyle(Paint.Style.FILL);paint.setShader(new LinearGradient(x,head.top,x,head.bottom,new int[]{0xff5a6d8c,0xff233044,0xff121a2a},new float[]{0,.28f,1},Shader.TileMode.CLAMP));c.drawRoundRect(head,u*.80f,u*.86f,paint);paint.setShader(null);
            RectF rim=new RectF(head);rim.inset(u*.045f,u*.045f);stroke(c,tint(hue,110),dp(1.4f));c.drawRoundRect(rim,u*.78f,u*.82f,paint);
            for(int side=-1;side<=1;side+=2){float ex=x+side*u*.56f,ey=y-u*.02f;
                paint.setStyle(Paint.Style.FILL);paint.setShader(new RadialGradient(ex,ey,u*.78f,new int[]{tint(hue,happy?86:58),tint(hue,20),0},new float[]{0,.62f,1},Shader.TileMode.CLAMP));c.drawCircle(ex,ey,u*.78f,paint);paint.setShader(null);
            }
            float er=u*(listen?.44f:think?.37f:.41f);
            for(int side=-1;side<=1;side+=2){float ex=x+side*u*.56f,ey=y-u*.02f;float ry=er*blink;
                paint.setStyle(Paint.Style.FILL);for(int gl=3;gl>0;gl--){paint.setColor(tint(hue,12+gl*5));float sp=u*.03f*gl;c.drawOval(ex-er-sp*1.4f,ey-ry-sp*1.4f,ex+er+sp*1.4f,ey+ry+sp*1.4f,paint);}
                paint.setShader(new RadialGradient(ex-er*.28f,ey-ry*.32f,er*1.35f,new int[]{0xfffffbef,hue,tint(hue,215)},new float[]{0,.55f,1},Shader.TileMode.CLAMP));c.drawOval(ex-er,ey-ry,ex+er,ey+ry,paint);paint.setShader(null);
                if(blink>.45f){float px=ex+gx*u*.13f+(think?side*u*.02f:0),py=ey+gy*u*.11f;
                    paint.setStyle(Paint.Style.FILL);paint.setColor(0xff08121f);c.drawCircle(px,py,er*.46f,paint);
                    paint.setShader(new RadialGradient(px,py,er*.42f,new int[]{0xff3a6f86,0xff0a1b2c},null,Shader.TileMode.CLAMP));c.drawCircle(px,py,er*.36f,paint);paint.setShader(null);
                    paint.setStyle(Paint.Style.FILL);paint.setColor(0xfff4ffff);c.drawCircle(px-er*.14f,py-er*.16f,er*.12f,paint);paint.setColor(0x80ffffff);c.drawCircle(px+er*.16f,py+er*.12f,er*.06f,paint);
                }
                stroke(c,tint(hue,happy?230:130),u*.04f);
                Path brow=new Path();brow.moveTo(ex-side*u*.30f,ey-er*.92f);brow.quadTo(ex,ey-er*(happy?1.32f:1.16f),ex+side*u*.30f,ey-er*.86f);c.drawPath(brow,paint);
                paint.setStyle(Paint.Style.FILL);paint.setShader(new RadialGradient(ex+side*u*.14f,ey+er*.95f,u*.22f,new int[]{tint(hue,happy?116:40),0},null,Shader.TileMode.CLAMP));c.drawCircle(ex+side*u*.14f,ey+er*.95f,u*.22f,paint);paint.setShader(null);
            }
            paint.setStyle(Paint.Style.FILL);for(int i=-1;i<=1;i++){paint.setColor(tint(hue,i==0?170:60));c.drawCircle(x+i*u*.10f,head.top+u*.16f,u*.024f,paint);}
            float by=y+u*.30f;
            if(talk){
                float amp=reducedMotion?u*.10f:u*(.07f+.09f*Math.abs(sin(t*9)));
                Path upper=new Path();upper.moveTo(x-u*.15f,by);upper.lineTo(x+u*.15f,by);upper.lineTo(x,by+u*.14f);upper.close();
                paint.setStyle(Paint.Style.FILL);paint.setShader(new LinearGradient(x,by,x,by+u*.14f,new int[]{tint(hue,255),tint(hue,190)},null,Shader.TileMode.CLAMP));c.drawPath(upper,paint);paint.setShader(null);
                Path lower=new Path();lower.moveTo(x-u*.10f,by+u*.14f+amp*.4f);lower.lineTo(x+u*.10f,by+u*.14f+amp*.4f);lower.lineTo(x,by+u*.24f+amp);lower.close();
                paint.setStyle(Paint.Style.FILL);paint.setColor(tint(hue,170));c.drawPath(lower,paint);stroke(c,0xff0a1424,dp(1.4f));c.drawPath(lower,paint);
            }else{
                Path beak=new Path();beak.moveTo(x-u*.16f,by);beak.lineTo(x+u*.16f,by);beak.lineTo(x,by+u*.24f);beak.close();
                paint.setStyle(Paint.Style.FILL);paint.setShader(new LinearGradient(x,by,x,by+u*.24f,new int[]{tint(hue,255),tint(hue,180)},null,Shader.TileMode.CLAMP));c.drawPath(beak,paint);paint.setShader(null);
                stroke(c,0xff0a1424,dp(1.6f));c.drawPath(beak,paint);
            }
        }

        // Style 3: pointed-eared fox with a soft muzzle and whiskers.
        void drawFox(){
            drawShadow(null);
            for(int side=-1;side<=1;side+=2){
                Path ear=new Path();ear.moveTo(x+side*u*1.24f,y-u*.50f);ear.lineTo(x+side*u*1.08f,y-u*1.46f);ear.lineTo(x+side*u*.34f,y-u*.90f);ear.close();
                paint.setStyle(Paint.Style.FILL);paint.setShader(new LinearGradient(x+side*u*1.08f,y-u*1.46f,x+side*u*.7f,y-u*.5f,new int[]{0xff4c5d7c,0xff1b2740},null,Shader.TileMode.CLAMP));c.drawPath(ear,paint);paint.setShader(null);
                stroke(c,tint(hue,120),dp(1.4f));c.drawPath(ear,paint);
                Path inner=new Path();inner.moveTo(x+side*u*1.16f,y-u*.62f);inner.lineTo(x+side*u*1.02f,y-u*1.20f);inner.lineTo(x+side*u*.62f,y-u*.86f);inner.close();
                paint.setStyle(Paint.Style.FILL);paint.setColor(tint(hue,95));c.drawPath(inner,paint);
            }
            RectF head=new RectF(x-u*1.28f,y-u*.80f,x+u*1.28f,y+u*.88f);
            paint.setStyle(Paint.Style.FILL);paint.setShader(new LinearGradient(x,head.top,x,head.bottom,new int[]{0xff667a99,0xff233044,0xff121a2a},new float[]{0,.3f,1},Shader.TileMode.CLAMP));c.drawRoundRect(head,u*.68f,u*.74f,paint);paint.setShader(null);
            RectF rim=new RectF(head);rim.inset(u*.045f,u*.045f);stroke(c,tint(hue,110),dp(1.4f));c.drawRoundRect(rim,u*.66f,u*.72f,paint);
            paint.setStyle(Paint.Style.FILL);paint.setShader(new RadialGradient(x,y+u*.42f,u*.82f,new int[]{tint(hue,happy?150:110),tint(hue,42),0},new float[]{0,.66f,1},Shader.TileMode.CLAMP));c.drawOval(x-u*.66f,y+u*.14f,x+u*.66f,y+u*.94f,paint);paint.setShader(null);
            float ew=u*.34f,eh=u*(listen?.30f:think?.25f:.28f)*blink;
            for(int side=-1;side<=1;side+=2){float ex=x+side*u*.62f,ey=y-u*.14f;RectF eye=new RectF(ex-ew,ey-eh,ex+ew,ey+eh);float rounding=eh*.95f;
                paint.setStyle(Paint.Style.FILL);for(int gl=3;gl>0;gl--){paint.setColor(tint(hue,14+gl*5));float sp=u*.024f*gl;c.drawRoundRect(new RectF(eye.left-sp,eye.top-sp*.7f,eye.right+sp,eye.bottom+sp*.7f),rounding,rounding,paint);}
                paint.setShader(new LinearGradient(ex,eye.top,ex,eye.bottom,new int[]{0xfffff6e6,hue,tint(hue,215)},new float[]{0,.45f,1},Shader.TileMode.CLAMP));c.drawRoundRect(eye,rounding,rounding,paint);paint.setShader(null);
                if(blink>.48f){Path clip=new Path();clip.addRoundRect(eye,rounding,rounding,Path.Direction.CW);c.save();c.clipPath(clip);
                    float px=ex+gx*u*.12f,py=ey+gy*u*.10f;paint.setShader(new RadialGradient(px,py,u*.22f,new int[]{0xff3b6f80,0xff0c2638},null,Shader.TileMode.CLAMP));c.drawCircle(px,py,u*.21f,paint);paint.setShader(null);
                    paint.setStyle(Paint.Style.FILL);paint.setColor(0xff060c18);c.drawCircle(px,py,u*.13f,paint);paint.setColor(0xfff4ffff);c.drawCircle(px-u*.062f,py-u*.07f,u*.055f,paint);paint.setColor(0x90ffffff);c.drawCircle(px+u*.075f,py+u*.05f,u*.024f,paint);c.restore();}
                stroke(c,tint(hue,happy?225:125),u*.038f);RectF brow=new RectF(ex-ew*.88f,ey-eh-u*.30f,ex+ew*.88f,ey-eh-u*.02f);c.drawArc(brow,200+side*(think?10:0),140,false,paint);
                paint.setStyle(Paint.Style.FILL);paint.setShader(new RadialGradient(ex+side*u*.15f,ey+u*.42f,u*.24f,new int[]{tint(hue,happy?116:42),0},null,Shader.TileMode.CLAMP));c.drawCircle(ex+side*u*.15f,ey+u*.42f,u*.24f,paint);paint.setShader(null);
            }
            stroke(c,tint(hue,105),dp(1.4f));
            for(int side=-1;side<=1;side+=2)for(int i=0;i<2;i++){float wy=y+u*(.36f+i*.14f);Path wh=new Path();wh.moveTo(x+side*u*.62f,wy);wh.lineTo(x+side*u*1.34f,wy+(i==0?-u*.06f:u*.10f));c.drawPath(wh,paint);}
            RectF nose=new RectF(x-u*.085f,y+u*.32f,x+u*.085f,y+u*.45f);
            paint.setStyle(Paint.Style.FILL);paint.setShader(new LinearGradient(x,nose.top,x,nose.bottom,new int[]{0xff22364f,0xff060d18},null,Shader.TileMode.CLAMP));c.drawOval(nose,paint);paint.setShader(null);
            stroke(c,0x508da9ce,dp(1.2f));c.drawOval(nose,paint);
            paint.setStyle(Paint.Style.FILL);paint.setColor(tint(hue,120));c.drawOval(x-u*.055f,y+u*.335f,x-u*.015f,y+u*.365f,paint);
            if(talk){
                float amp=reducedMotion?u*.10f:u*(.08f+.095f*Math.abs(sin(t*9)));
                RectF mouth=new RectF(x-u*.18f,y+u*.58f-amp,x+u*.18f,y+u*.58f+amp);paint.setStyle(Paint.Style.FILL);paint.setColor(0xff091525);c.drawOval(mouth,paint);stroke(c,hue,u*.036f);c.drawOval(mouth,paint);
            }else{
                stroke(c,hue,u*.044f);float my=y+u*.54f;Path stem=new Path();stem.moveTo(x,y+u*.45f);stem.lineTo(x,my);c.drawPath(stem,paint);
                Path mouth=new Path();
                if(mode.equals("error")){mouth.moveTo(x-u*.18f,my);mouth.quadTo(x,my-u*.14f,x+u*.18f,my);}
                else{mouth.moveTo(x-u*.20f,my+u*.02f);mouth.quadTo(x,my+u*(happy?.20f:.14f),x+u*.20f,my+u*.02f);}
                c.drawPath(mouth,paint);
            }
        }

        // Style 4: round cat with slit pupils, whiskers and forehead stripes.
        void drawCat(){
            drawShadow(null);
            for(int side=-1;side<=1;side+=2){
                Path ear=new Path();ear.moveTo(x+side*u*1.20f,y-u*.42f);ear.lineTo(x+side*u*1.02f,y-u*1.34f);ear.lineTo(x+side*u*.30f,y-u*.84f);ear.close();
                paint.setStyle(Paint.Style.FILL);paint.setShader(new LinearGradient(x+side*u*1.02f,y-u*1.34f,x+side*u*.7f,y-u*.42f,new int[]{0xff4a5a78,0xff1b2740},null,Shader.TileMode.CLAMP));c.drawPath(ear,paint);paint.setShader(null);
                stroke(c,tint(hue,120),dp(1.4f));c.drawPath(ear,paint);
                Path inner=new Path();inner.moveTo(x+side*u*1.10f,y-u*.60f);inner.lineTo(x+side*u*.98f,y-u*1.10f);inner.lineTo(x+side*u*.58f,y-u*.80f);inner.close();
                paint.setStyle(Paint.Style.FILL);paint.setColor(tint(hue,100));c.drawPath(inner,paint);
            }
            RectF head=new RectF(x-u*1.30f,y-u*.84f,x+u*1.30f,y+u*.92f);
            paint.setStyle(Paint.Style.FILL);paint.setShader(new LinearGradient(x,head.top,x,head.bottom,new int[]{0xff64789a,0xff233044,0xff121a2a},new float[]{0,.3f,1},Shader.TileMode.CLAMP));c.drawRoundRect(head,u*.82f,u*.88f,paint);paint.setShader(null);
            RectF rim=new RectF(head);rim.inset(u*.045f,u*.045f);stroke(c,tint(hue,110),dp(1.4f));c.drawRoundRect(rim,u*.80f,u*.86f,paint);
            stroke(c,tint(hue,120),u*.05f);
            for(int i=-1;i<=1;i++){float sx=x+i*u*.20f;Path stripe=new Path();stripe.moveTo(sx,y-u*.76f);stripe.lineTo(sx+i*u*.04f,y-u*.56f);c.drawPath(stripe,paint);}
            float ew=u*.33f,eh=u*(listen?.42f:think?.34f:.38f)*blink;
            for(int side=-1;side<=1;side+=2){float ex=x+side*u*.58f,ey=y-u*.08f;RectF eye=new RectF(ex-ew,ey-eh,ex+ew,ey+eh);float rounding=ew*.95f;
                paint.setStyle(Paint.Style.FILL);for(int gl=3;gl>0;gl--){paint.setColor(tint(hue,14+gl*5));float sp=u*.026f*gl;c.drawRoundRect(new RectF(eye.left-sp,eye.top-sp,eye.right+sp,eye.bottom+sp),rounding,rounding,paint);}
                paint.setShader(new LinearGradient(ex,eye.top,ex,eye.bottom,new int[]{0xfffff8e8,hue,tint(hue,215)},new float[]{0,.45f,1},Shader.TileMode.CLAMP));c.drawRoundRect(eye,rounding,rounding,paint);paint.setShader(null);
                if(blink>.48f){Path clip=new Path();clip.addRoundRect(eye,rounding,rounding,Path.Direction.CW);c.save();c.clipPath(clip);
                    float px=ex+gx*u*.14f,py=ey+gy*u*.11f;paint.setStyle(Paint.Style.FILL);paint.setColor(0xff07111d);c.drawRoundRect(new RectF(px-u*.055f,py-eh*.74f,px+u*.055f,py+eh*.74f),u*.055f,u*.055f,paint);
                    paint.setColor(0xfff4ffff);c.drawCircle(px-u*.13f,py-u*.17f,u*.058f,paint);paint.setColor(0x90ffffff);c.drawCircle(px+u*.12f,py+u*.10f,u*.025f,paint);c.restore();}
                stroke(c,tint(hue,happy?225:125),u*.038f);RectF brow=new RectF(ex-ew*.88f,ey-eh-u*.30f,ex+ew*.88f,ey-eh-u*.02f);c.drawArc(brow,200+side*(think?10:0),140,false,paint);
                paint.setStyle(Paint.Style.FILL);paint.setShader(new RadialGradient(ex+side*u*.15f,ey+u*.42f,u*.24f,new int[]{tint(hue,happy?116:42),0},null,Shader.TileMode.CLAMP));c.drawCircle(ex+side*u*.15f,ey+u*.42f,u*.24f,paint);paint.setShader(null);
            }
            stroke(c,tint(hue,110),dp(1.3f));
            for(int side=-1;side<=1;side+=2)for(int i=-1;i<=1;i++){float sy=y+u*(.44f+i*.05f);Path wh=new Path();wh.moveTo(x+side*u*.56f,sy);wh.lineTo(x+side*u*1.38f,sy+i*u*.13f);c.drawPath(wh,paint);}
            Path nose=new Path();nose.moveTo(x-u*.10f,y+u*.30f);nose.lineTo(x+u*.10f,y+u*.30f);nose.lineTo(x,y+u*.42f);nose.close();
            paint.setStyle(Paint.Style.FILL);paint.setColor(tint(hue,235));c.drawPath(nose,paint);stroke(c,0xff0a1424,dp(1.4f));c.drawPath(nose,paint);
            if(talk){
                float amp=reducedMotion?u*.10f:u*(.08f+.095f*Math.abs(sin(t*9)));
                RectF mouth=new RectF(x-u*.18f,y+u*.60f-amp,x+u*.18f,y+u*.60f+amp);paint.setStyle(Paint.Style.FILL);paint.setColor(0xff091525);c.drawOval(mouth,paint);stroke(c,hue,u*.036f);c.drawOval(mouth,paint);
            }else{
                stroke(c,hue,u*.044f);float my=y+u*.50f;Path mouth=new Path();
                if(mode.equals("error")){mouth.moveTo(x-u*.20f,my+u*.04f);mouth.quadTo(x,my-u*.12f,x+u*.20f,my+u*.04f);}
                else{mouth.moveTo(x,y+u*.42f);mouth.lineTo(x,my);mouth.moveTo(x,my);mouth.quadTo(x-u*.10f,my+u*(happy?.16f:.10f),x-u*.24f,my+u*(happy?.04f:.02f));mouth.moveTo(x,my);mouth.quadTo(x+u*.10f,my+u*(happy?.16f:.10f),x+u*.24f,my+u*(happy?.04f:.02f));}
                c.drawPath(mouth,paint);
            }
        }
    }
}
