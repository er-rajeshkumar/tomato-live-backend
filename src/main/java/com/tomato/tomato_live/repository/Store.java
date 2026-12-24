package com.tomato.tomato_live.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.tomato.tomato_live.entity.Domain.Customer;
import com.tomato.tomato_live.entity.Domain.Delivery;
import com.tomato.tomato_live.entity.Domain.DeliveryOffer;
import com.tomato.tomato_live.entity.Domain.History;
import com.tomato.tomato_live.entity.Domain.MenuItem;
import com.tomato.tomato_live.entity.Domain.OfferStatus;
import com.tomato.tomato_live.entity.Domain.OrderItem;
import com.tomato.tomato_live.entity.Domain.Payment;
import com.tomato.tomato_live.entity.Domain.PaymentEvent;
import com.tomato.tomato_live.entity.Domain.Restaurant;
import com.tomato.tomato_live.entity.Domain.Rider;
import com.tomato.tomato_live.entity.Domain.RiderLocation;
import com.tomato.tomato_live.entity.Domain.RiderStatus;
import com.tomato.tomato_live.entity.Domain.User;
import com.tomato.tomato_live.entity.Order;

import jakarta.persistence.LockModeType;

/** Nested repositories are enabled explicitly on the application class. */
public final class Store {
	private Store() {
	}

	public interface Users extends JpaRepository<User, Long> {
		Optional<User> findByEmail(String email);
	}

	public interface Customers extends JpaRepository<Customer, Long> {
		Optional<Customer> findByUserId(Long userId);
	}

	public interface Restaurants extends JpaRepository<Restaurant, Long> {
		Optional<Restaurant> findByUserId(Long userId);
	}

	public interface Menu extends JpaRepository<MenuItem, Long> {
		List<MenuItem> findByRestaurantIdAndActiveTrue(Long restaurantId);

		Optional<MenuItem> findByIdAndRestaurantId(Long id, Long restaurantId);
	}

	public interface Riders extends JpaRepository<Rider, Long> {
		Optional<Rider> findByUserId(Long userId);

		@Lock(LockModeType.PESSIMISTIC_WRITE)
		@Query("select r from Rider r where r.id=:id")
		Optional<Rider> lock(@Param("id") Long id);

		List<Rider> findByStatusNotAndLastSeenBefore(RiderStatus status, java.time.Instant cutoff);
	}

	public interface Locations extends JpaRepository<RiderLocation, Long> {
	}

	public interface Orders extends JpaRepository<Order, Long> {
		@Query("select o from Order o left join Delivery d on d.orderId=o.orderId where o.status in :statuses and (d.id is null or d.riderId is null) order by o.createdAt asc")
		List<Order> dispatchable(@Param("statuses") List<com.tomato.tomato_live.enums.OrderStatus> statuses,
				org.springframework.data.domain.Pageable pageable);

		List<Order> findByStatusIn(List<com.tomato.tomato_live.enums.OrderStatus> statuses,
				org.springframework.data.domain.Pageable pageable);

		Optional<Order> findByCustomerIdAndIdempotencyKey(Long customerId, String key);

		List<Order> findByCustomerIdOrderByCreatedAtDesc(Long customerId,
				org.springframework.data.domain.Pageable pageable);

		List<Order> findByRestaurantIdOrderByCreatedAtDesc(Long restaurantId,
				org.springframework.data.domain.Pageable pageable);

		@Lock(LockModeType.PESSIMISTIC_WRITE)
		@Query("select o from Order o where o.orderId=:id")
		Optional<Order> lock(@Param("id") Long id);
	}

	public interface Items extends JpaRepository<OrderItem, Long> {
		List<OrderItem> findByOrderId(Long orderId);
	}

	public interface Histories extends JpaRepository<History, Long> {
		List<History> findByOrderIdOrderByChangedAtAsc(Long id);
	}

	public interface Payments extends JpaRepository<Payment, Long> {
		Optional<Payment> findByOrderId(Long orderId);
	}

	public interface Events extends JpaRepository<PaymentEvent, String> {
	}

	public interface Deliveries extends JpaRepository<Delivery, Long> {
		Optional<Delivery> findByOrderId(Long id);

		@Lock(LockModeType.PESSIMISTIC_WRITE)
		@Query("select d from Delivery d where d.orderId=:id")
		Optional<Delivery> lockByOrderId(@Param("id") Long id);

		List<Delivery> findByRiderIdAndCompletedAtIsNull(Long riderId);
	}

	public interface Offers extends JpaRepository<DeliveryOffer, Long> {
		List<DeliveryOffer> findByRiderIdAndStatusAndExpiresAtAfter(Long riderId, OfferStatus status,
				java.time.Instant now);

		List<DeliveryOffer> findByOrderIdOrderByCreatedAtAsc(Long orderId);

		Optional<DeliveryOffer> findFirstByOrderIdAndStatus(Long orderId, OfferStatus status);

		List<DeliveryOffer> findByStatusAndExpiresAtBefore(OfferStatus status, java.time.Instant now);
	}
}