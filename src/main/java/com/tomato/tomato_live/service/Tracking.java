package com.tomato.tomato_live.service;

import java.io.IOException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import com.tomato.tomato_live.service.Core.OrdersService;

@Service
public class Tracking {
    private final ConcurrentHashMap<Long,CopyOnWriteArrayList<SseEmitter>> clients=new ConcurrentHashMap<>();
    private final OrdersService orders;
    public Tracking(OrdersService orders) { this.orders=orders; }
    public SseEmitter subscribe(Long user,String role,Long orderId) {
        var snapshot=orders.get(user,role,orderId);
        SseEmitter emitter=new SseEmitter(30*60*1000L);
        clients.computeIfAbsent(orderId,k -> new CopyOnWriteArrayList<>()).add(emitter);
        Runnable remove=() -> clients.getOrDefault(orderId,new CopyOnWriteArrayList<>()).remove(emitter);
        emitter.onCompletion(remove); emitter.onError(e -> remove.run()); emitter.onTimeout(remove);
        try { emitter.send(SseEmitter.event().name("status").data(snapshot)); } catch(IOException ex) { remove.run(); emitter.complete(); }
        return emitter;
    }
    public void afterCommit(Long id,String type,Object payload) {
        if(TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { publish(id,type,payload); }
            });
        } else publish(id,type,payload);
    }
    public void publish(Long id,String type,Object payload) {
        for(SseEmitter emitter:clients.getOrDefault(id,new CopyOnWriteArrayList<>())) {
            try { emitter.send(SseEmitter.event().name(type).data(payload)); }
            catch(Exception ex) { clients.get(id).remove(emitter); emitter.complete(); }
        }
    }
}