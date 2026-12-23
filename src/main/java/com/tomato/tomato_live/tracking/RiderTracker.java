package com.tomato.tomato_live.tracking;

import java.time.Instant;

import org.springframework.data.geo.Point;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.tomato.tomato_live.dto.Api.Location;
import com.tomato.tomato_live.entity.Domain.Delivery;
import com.tomato.tomato_live.entity.Domain.Rider;
import com.tomato.tomato_live.entity.Domain.RiderLocation;
import com.tomato.tomato_live.entity.Domain.RiderStatus;
import com.tomato.tomato_live.repository.Store.Deliveries;
import com.tomato.tomato_live.repository.Store.Locations;
import com.tomato.tomato_live.repository.Store.Riders;
import com.tomato.tomato_live.service.Core;
import com.tomato.tomato_live.service.Core.ActorsService;
import com.tomato.tomato_live.service.Tracking;

@Service
public class RiderTracker {
	public static final String GEO = "riders:geo";
	private final Riders riders;
	private final Locations locations;
	private final Deliveries deliveries;
	private final ActorsService actors;
	private final StringRedisTemplate redis;
	private final Tracking tracking;

	public RiderTracker(Riders riders, Locations locations, Deliveries deliveries, ActorsService actors,
			StringRedisTemplate redis, Tracking tracking) {
		this.riders = riders;
		this.locations = locations;
		this.deliveries = deliveries;
		this.actors = actors;
		this.redis = redis;
		this.tracking = tracking;
	}

	@Transactional
	public void ping(Long user, Long id, Location request) {
		if (!actors.rider(user).equals(id))
			throw Core.forbidden();
		Double lat = request.lat(), lng = request.lng();
		if (lat == null || lng == null || !Double.isFinite(lat) || !Double.isFinite(lng) || Math.abs(lat) > 90
				|| Math.abs(lng) > 180)
			throw Core.bad("Invalid coordinates");
		Rider rider = riders.lock(id).orElseThrow(Core::missing);
		rider.setLastSeen(Instant.now());
		rider.setStatus(rider.getActiveDeliveries() >= rider.getCapacity() ? RiderStatus.BUSY : RiderStatus.AVAILABLE);
		RiderLocation location = locations.findById(id).orElseGet(RiderLocation::new);
		location.setRiderId(id);
		location.setLat(lat);
		location.setLng(lng);
		location.setUpdatedAt(rider.getLastSeen());
		locations.save(location);
		redis.opsForGeo().add(GEO, new Point(lng, lat), id.toString());
		for (Delivery d : deliveries.findByRiderIdAndCompletedAtIsNull(id)) {
			tracking.afterCommit(d.getOrderId(), "location", request);
			tracking.publishEtaAfterCommit(d.getOrderId());
		}
	}

	@Scheduled(fixedDelay = 5000)
	@Transactional
	public void expire() {
		for (Rider rider : riders.findByStatusNotAndLastSeenBefore(RiderStatus.OFFLINE,
				Instant.now().minusSeconds(60))) {
			Rider locked = riders.lock(rider.getId()).orElseThrow(Core::missing);
			if (locked.getLastSeen() != null && locked.getLastSeen().isBefore(Instant.now().minusSeconds(60))) {
				locked.setStatus(RiderStatus.OFFLINE);
				redis.opsForGeo().remove(GEO, locked.getId().toString());
			}
		}
	}
}