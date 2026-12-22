package com.tomato.tomato_live.service;

import java.io.IOException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import com.tomato.tomato_live.service.Core.OrdersService;
import com.tomato.tomato_live.tracking.EtaEstimator;

@Service
public class Tracking {
    private final ConcurrentHashMap<Long,CopyOnWriteArrayList<SseEmitter>> clients=new ConcurrentHashMap<>();
    private final OrdersService orders;
    private final EtaEstimator eta;
    public Tracking(OrdersService orders,EtaEstimator eta) { this.orders=orders; this.eta=eta; }
    private void removeEmitter(Long orderId,SseEmitter emitter) {
        clients.computeIfPresent(orderId,(id,list) -> {
            list.remove(emitter);
            return list.isEmpty() ? null : list;
        });
    }
    public SseEmitter subscribe(Long user,String role,Long orderId) {
        var snapshot=orders.get(user,role,orderId);
        SseEmitter emitter=new SseEmitter(30*60*1000L);
        clients.computeIfAbsent(orderId,k -> new CopyOnWriteArrayList<>()).add(emitter);
        Runnable remove=() -> removeEmitter(orderId,emitter);
        emitter.onCompletion(remove); emitter.onError(e -> remove.run()); emitter.onTimeout(remove);
        try {
            emitter.send(SseEmitter.event().name("status").data(snapshot));
            emitter.send(SseEmitter.event().name("eta").data(eta.estimate(orderId)));
        } catch(IOException ex) { remove.run(); emitter.complete(); }
        return emitter;
    }
    public void publishEtaAfterCommit(Long orderId) { afterCommit(orderId,"eta",eta.estimate(orderId)); }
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
            catch(Exception ex) { removeEmitter(id,emitter); emitter.complete(); }
        }
    }
}
