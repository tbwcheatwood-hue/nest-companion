package com.nest.companion;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.*;
import java.net.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
import org.json.*;
import org.junit.BeforeClass;
import org.junit.Test;

public class ApiTest {
    static Fake last; static int calls=0, code=200; static String kind="application/json",response="";static byte[] binary=null;static int count=0;
    static void eq(Object a,Object b){assertEquals(a,b);count++;}
    static void throwsIo(Action x,String expected)throws Exception {try{x.go();fail("did not throw");}catch(IOException e){assertTrue(e.getMessage(),e.getMessage().contains(expected));count++;}}
    interface Action{void go()throws Exception;}
    static class Fake extends HttpURLConnection {
        ByteArrayOutputStream written=new ByteArrayOutputStream();Map<String,String> headers=new HashMap<>();
        Fake(URL u){super(u);calls++;last=this;}public void connect(){}public void disconnect(){}public boolean usingProxy(){return false;}public void setRequestProperty(String k,String v){headers.put(k,v);}public int getResponseCode(){return code;}public String getContentType(){return kind;}public InputStream getInputStream(){return new ByteArrayInputStream(binary!=null?binary:response.getBytes(StandardCharsets.UTF_8));}public OutputStream getOutputStream(){return written;}
    }

    @BeforeClass public static void installFixtures(){
        // Every HTTP connection in this JVM goes to the Fake above, never to a real server.
        URL.setURLStreamHandlerFactory(protocol->protocol.equals("http")?new URLStreamHandler(){protected URLConnection openConnection(URL u){return new Fake(u);}protected URLConnection openConnection(URL u,Proxy p){return new Fake(u);}}:null);
    }

    @Test public void providerAndSpeechFixtures() throws Exception {
        JSONArray messages=new JSONArray().put(new JSONObject().put("role","user").put("content","hello"));
        for(int port:new int[]{1234,11434,8080}){
            ApiClient cl=new ApiClient("http://100.64.0.10:"+port+(port==8080?"/v1/":""),port==8080?"test-gateway":"");
            response="{\"data\":[{\"id\":\"local-test\"}]}";kind="application/json";code=200;
            eq(cl.models(new ApiClient.Cancel()),Arrays.asList("local-test"));eq(last.getURL().getPort(),port);eq(last.getURL().getPath(),"/v1/models");eq(last.headers.get("Authorization"),port==8080?"Bearer test-gateway":null);
            response="{\"choices\":[{\"message\":{\"content\":\"Hello!\"}}]}";eq(cl.chat("local-test",messages,false,80,new ApiClient.Cancel(),null),"Hello!");eq(last.getRequestMethod(),"POST");eq(last.getURL().getPath(),"/v1/chat/completions");JSONObject sent=new JSONObject(last.written.toString("UTF-8"));eq(sent.getString("model"),"local-test");eq(sent.getBoolean("stream"),false);eq(sent.getJSONArray("messages").getJSONObject(0).getString("content"),"hello");
            kind="text/event-stream";response="data: {\"choices\":[{\"delta\":{\"content\":\"Hi \"}}]}\n\ndata: {\"choices\":[{\"delta\":{\"content\":\"Tim\"},\"finish_reason\":\"stop\"}]}\n\ndata: [DONE]\n\n";StringBuilder streamed=new StringBuilder();eq(cl.chat("local-test",messages,true,80,new ApiClient.Cancel(),streamed::append),"Hi Tim");eq(streamed.toString(),"Hi Tim");
            response="data: {\"choices\":[{\"delta\":{\"content\":\"partial\"}}]}\n\n";throwsIo(()->cl.chat("local-test",messages,true,80,new ApiClient.Cancel(),null),"before completion");
            code=500;throwsIo(()->cl.chat("local-test",messages,false,80,new ApiClient.Cancel(),null),"HTTP 500");code=401;throwsIo(()->cl.models(new ApiClient.Cancel()),"HTTP 401");code=200;
            ApiClient.Cancel cancel=new ApiClient.Cancel();cancel.cancel();int old=calls;throwsIo(()->cl.models(cancel),"Cancelled");eq(calls,old);
        }
        ApiClient voice = new ApiClient("http://100.64.0.10:8880/v1","voice-token");
        byte[] wav=new byte[46]; wav[0]='R';wav[1]='I';wav[2]='F';wav[3]='F';wav[8]='W';wav[9]='A';wav[10]='V';wav[11]='E';binary=wav;kind="audio/wav";code=200;
        eq(voice.speech("hello","af_heart",.95,new ApiClient.Cancel()).length,46);eq(last.getURL().getPath(),"/v1/audio/speech");eq(last.headers.get("Authorization"),"Bearer voice-token");JSONObject speech=new JSONObject(last.written.toString("UTF-8"));eq(speech.getString("input"),"hello");eq(speech.getString("model"),"kokoro");eq(speech.getString("voice"),"af_heart");eq(speech.getString("response_format"),"wav");eq(speech.getDouble("speed"),.95);
        binary="not audio".getBytes(StandardCharsets.UTF_8);throwsIo(()->voice.speech("hello","af_heart",1,new ApiClient.Cancel()),"valid WAV");binary=null;throwsIo(()->voice.speech("hello","af_heart",99,new ApiClient.Cancel()),"Invalid speech speed");
        throwsIo(()->new ApiClient("http://8.8.8.8:1234/v1","abc"),"private");throwsIo(()->new ApiClient("http://127.0.0.1:1234/v1","abc"),"private");throwsIo(()->new ApiClient("http://public.example/v1","abc"),"private IPv4");throwsIo(()->new ApiClient("http://user@100.64.0.10:1234/v1","abc"),"without credentials");
        assertTrue(count>=65);
        System.out.println("PASS: "+count+" assertions using JVM-controlled HTTP fixtures (not real provider servers)");
    }
}
