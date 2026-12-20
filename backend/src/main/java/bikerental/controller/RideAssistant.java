package bikerental.controller;

import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.Map;
import java.util.List;
import org.springframework.web.bind.annotation.*;
import org.springframework.beans.factory.annotation.Value;
import tools.jackson.databind.ObjectMapper;

@org.springframework.stereotype.Component
public class RideAssistant {
    private final HttpClient client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();
    private final ObjectMapper json=new ObjectMapper();
    @Value("${GEMINI_API_KEY:}") private String key;
    @Value("${GEMINI_MODEL:}") private String model;
    private long reset;
    private int requests;
    private synchronized boolean available(){
        long now=System.currentTimeMillis();
        if(now>=reset){reset=now+60000;requests=0;}
        return ++requests<=10;
    }

    public record Question(String question){}
    
    public Map<String,String> ask(@RequestBody Question input){
        String q=input.question();
        var offline=Map.of("answer","");
        if(q==null || q.isBlank() || q.length()>180 || q.matches("(?s).*(@|[0-9]{6}).*") ||
           key.isBlank() || !model.matches("gemini-[a-zA-Z0-9.-]+") || !available()) return offline;
        String rules="BikeRental FAQ only. Reply in the user's language in two sentences. "
            +"Use only these facts: payment at pickup, cancel pending requests in My Bookings, "
            +"pickup opens 30 minutes early, extensions require staff approval, reviews after return. "
            +"For anything else say you cannot confirm. Never include links or request personal data. You cannot perform actions.";
        try{
            var payload=Map.of("system_instruction",Map.of("parts",List.of(Map.of("text",rules))),
                "contents",List.of(Map.of("parts",List.of(Map.of("text",q)))),
                "generationConfig",Map.of("maxOutputTokens",512));
            var request=HttpRequest.newBuilder(URI.create("https://generativelanguage.googleapis.com/v1beta/models/"+model+":generateContent"))
                .timeout(Duration.ofSeconds(10)).header("x-goog-api-key",key).header("Content-Type","application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload))).build();
            var response=client.send(request,HttpResponse.BodyHandlers.ofString());
            System.out.println("RentalGeminiProbe HTTP "+response.statusCode()); if(response.statusCode()==200){
                var answer=json.readTree(response.body()).at("/candidates/0/content/parts/0/text");
                if(answer.isString()) return Map.of("answer",answer.asString());
            }
        }catch(InterruptedException ex){Thread.currentThread().interrupt();}
        catch(java.io.IOException | RuntimeException ignored){ /* FAQ fallback */ }
        return offline;
    }

    @org.springframework.context.event.EventListener(org.springframework.boot.context.event.ApplicationReadyEvent.class)
    public void testAnswer(){
        java.util.concurrent.CompletableFuture.runAsync(()->{
            String answer=ask(new Question("When do I pay for my rental?")).get("answer");
            System.out.println("RentalGeminiProbe reply "+answer.replaceAll("[\\r\\n]"," ").substring(0,Math.min(answer.length(),260)));
        });
    }
}