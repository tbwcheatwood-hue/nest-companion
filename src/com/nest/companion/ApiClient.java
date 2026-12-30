package com.nest.companion;

import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

/** All providers use real OpenAI-compatible HTTP. No cloud fallback or mock responses. */
public final class ApiClient {
    public interface Delta { void accept(String text); }
    public static final class Cancel {
        private volatile boolean cancelled;
        private volatile HttpURLConnection connection;
        public void cancel(){ cancelled=true; HttpURLConnection c=connection; if(c!=null)c.disconnect(); }
        void check() throws IOException { if(cancelled||Thread.currentThread().isInterrupted()) throw new IOException("Cancelled"); }
        void attach(HttpURLConnection c) throws IOException { connection=c; check(); }
        void detach(HttpURLConnection c){ if(connection==c)connection=null; }
    }
    public final String base, token;
    public ApiClient(String raw, String token) throws Exception {
        URI u=new URI(raw.trim()); String host=u.getHost();
        if(host==null || u.getUserInfo()!=null || u.getQuery()!=null || u.getFragment()!=null || !Arrays.asList("http","https").contains(u.getScheme())) throw new IOException("Use http(s)://LAN-IP:port/v1, without credentials or query.");
        if("http".equals(u.getScheme()) && !host.matches("[0-9.]+")) throw new IOException("Unencrypted HTTP requires a private IPv4 address. Use HTTPS for a hostname.");
        for(InetAddress a: InetAddress.getAllByName(host)) if(!privateAddress(a)) throw new IOException("Only private LAN or Tailscale addresses are allowed.");
        String b=u.toASCIIString().replaceAll("/+$", ""); this.base=b.endsWith("/v1")?b:b+"/v1"; this.token=token==null?"":token.trim();
    }
    static boolean privateAddress(InetAddress a){
        if(a.isAnyLocalAddress()||a.isMulticastAddress()||a.isLoopbackAddress())return false;
        byte[] b=a.getAddress(); int x=b[0]&255, y=b[1]&255;
        return (b.length==4 && (x==10 || x==192&&y==168 || x==172&&y>=16&&y<=31 || x==100&&y>=64&&y<=127)) || (b.length==16 && (x&254)==252);
    }
    private HttpURLConnection open(String suffix, String body, Cancel cancel) throws Exception {
        cancel.check(); HttpURLConnection c=(HttpURLConnection)URI.create(base+suffix).toURL().openConnection(Proxy.NO_PROXY);
        c.setInstanceFollowRedirects(false);c.setConnectTimeout(8000);c.setReadTimeout(120000);c.setRequestProperty("Accept", "application/json, text/event-stream, audio/wav");
        if(!token.isEmpty())c.setRequestProperty("Authorization","Bearer "+token);
        try {
            cancel.attach(c);
            if(body!=null){c.setRequestMethod("POST");c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json; charset=utf-8");byte[] bytes=body.getBytes(StandardCharsets.UTF_8);c.setFixedLengthStreamingMode(bytes.length);try(OutputStream out=c.getOutputStream()){out.write(bytes);}}
            int status=c.getResponseCode();
            if(status<200||status>=300){String message=status==401||status==403?"Check the API/gateway token.":status==404?"Check the endpoint and model ID.":status==429?"Server is busy or rate limited.":status>=500?"Model server failed or is unavailable.":"Check provider configuration.";throw new IOException("HTTP "+status+": "+message);}
            return c;
        } catch(Exception e){c.disconnect();cancel.detach(c);throw e;}
    }
    static String read(InputStream in, int max) throws IOException {try(InputStream s=in; ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[4096];int n;while((n=s.read(b))!=-1){if(out.size()+n>max)throw new IOException("Response too large");out.write(b,0,n);}return out.toString("UTF-8");}}
    /** Speech service is configured separately from chat; require a bounded RIFF/WAVE response. */
    public byte[] speech(String text,String voice,double speed,Cancel cancel) throws Exception {
        if(text.trim().isEmpty()||text.length()>4000) throw new IOException("Speech text must contain 1–4000 characters.");
        if(!Double.isFinite(speed)||speed<0.7||speed>1.3) throw new IOException("Invalid speech speed.");
        JSONObject body=new JSONObject().put("model","kokoro").put("input",text).put("voice",voice).put("speed",speed).put("response_format","wav");
        HttpURLConnection c=open("/audio/speech",body.toString(),cancel);
        try(InputStream input=c.getInputStream(); ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] chunk=new byte[16384];int n;while((n=input.read(chunk))!=-1){cancel.check();if(out.size()+n>16*1024*1024)throw new IOException("Speech response too large.");out.write(chunk,0,n);}byte[] bytes=out.toByteArray();
            if(bytes.length<44 || bytes[0]!='R'||bytes[1]!='I'||bytes[2]!='F'||bytes[3]!='F'||bytes[8]!='W'||bytes[9]!='A'||bytes[10]!='V'||bytes[11]!='E')throw new IOException("The speech server did not return a valid WAV file.");
            return bytes;
        }finally{c.disconnect();cancel.detach(c);}
    }
    public List<String> models(Cancel cancel) throws Exception {
        HttpURLConnection c=open("/models",null,cancel);try{JSONArray data=new JSONObject(read(c.getInputStream(),1048576)).getJSONArray("data");ArrayList<String> result=new ArrayList<>();for(int i=0;i<data.length();i++){String id=data.getJSONObject(i).optString("id");if(!id.isEmpty())result.add(id);}return result;}finally{c.disconnect();cancel.detach(c);}
    }
    public String chat(String model,JSONArray messages,boolean stream,int maxTokens,Cancel cancel,Delta delta) throws Exception {
        if(model.trim().isEmpty())throw new IOException("Select a model first.");
        JSONObject body=new JSONObject().put("model",model).put("messages",messages).put("stream",stream).put("max_tokens",maxTokens);
        HttpURLConnection c=open("/chat/completions",body.toString(),cancel);
        try{
            String type=c.getContentType();
            if(type!=null&&type.contains("text/event-stream")){
                StringBuilder result=new StringBuilder();boolean done=false;int total=0;
                try(BufferedReader reader=new BufferedReader(new InputStreamReader(c.getInputStream(),StandardCharsets.UTF_8))){String line;while((line=reader.readLine())!=null){cancel.check();total+=line.length();if(total>2097152)throw new IOException("Stream too large");if(!line.startsWith("data:"))continue;String json=line.substring(5).trim();if(json.equals("[DONE]")){done=true;break;}JSONObject event=new JSONObject(json);if(event.has("error"))throw new IOException("Model server returned a stream error.");JSONArray choices=event.optJSONArray("choices");if(choices==null||choices.length()==0)continue;JSONObject choice=choices.getJSONObject(0);JSONObject d=choice.optJSONObject("delta");if(d!=null&&!d.isNull("content")){String text=d.optString("content","");result.append(text);if(delta!=null)delta.accept(text);}if(!choice.isNull("finish_reason"))done=true;}}
                if(!done)throw new IOException("Connection closed before completion.");if(result.toString().trim().isEmpty())throw new IOException("No text returned by this model.");return result.toString();
            }
            JSONObject o=new JSONObject(read(c.getInputStream(),2097152));if(o.has("error"))throw new IOException("Model server returned an error.");String text=o.getJSONArray("choices").getJSONObject(0).getJSONObject("message").optString("content","");if(text.trim().isEmpty()||"null".equals(text))throw new IOException("No text returned by this model.");if(delta!=null)delta.accept(text);return text;
        }finally{c.disconnect();cancel.detach(c);}
    }
}
