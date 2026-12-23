package com.tomato.tomato_live.config;

import java.math.BigDecimal;
import java.time.Instant;

import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.tomato.tomato_live.entity.Domain.Customer;
import com.tomato.tomato_live.entity.Domain.MenuItem;
import com.tomato.tomato_live.entity.Domain.Restaurant;
import com.tomato.tomato_live.entity.Domain.Rider;
import com.tomato.tomato_live.entity.Domain.RiderLocation;
import com.tomato.tomato_live.entity.Domain.RiderStatus;
import com.tomato.tomato_live.entity.Domain.Role;
import com.tomato.tomato_live.entity.Domain.User;
import com.tomato.tomato_live.repository.Store.Customers;
import com.tomato.tomato_live.repository.Store.Locations;
import com.tomato.tomato_live.repository.Store.Menu;
import com.tomato.tomato_live.repository.Store.Restaurants;
import com.tomato.tomato_live.repository.Store.Riders;
import com.tomato.tomato_live.repository.Store.Users;

@Configuration
public class DemoDataBootstrap {

	@Bean
	@ConditionalOnProperty(name = "app.seed-demo-data", havingValue = "true")
	ApplicationRunner demoSeed(Users users, Customers customers, Restaurants restaurants, Menu menu, Riders riders,
			Locations locations, PasswordEncoder passwords) {
		return args -> {
			// Keep seeding idempotent and avoid contaminating an existing environment.
			if (users.count() > 0 || restaurants.count() > 0 || riders.count() > 0) {
				return;
			}

			User customerUser = new User();
			customerUser.setEmail("demo.customer@tomato.live");
			customerUser.setPasswordHash(passwords.encode("DemoCustomer@123"));
			customerUser.setRole(Role.CUSTOMER);
			customerUser = users.save(customerUser);

			Customer customer = new Customer();
			customer.setUserId(customerUser.getId());
			customers.save(customer);

			User restaurantUser = new User();
			restaurantUser.setEmail("demo.restaurant@tomato.live");
			restaurantUser.setPasswordHash(passwords.encode("DemoRestaurant@123"));
			restaurantUser.setRole(Role.RESTAURANT);
			restaurantUser = users.save(restaurantUser);

			Restaurant restaurant = new Restaurant();
			restaurant.setUserId(restaurantUser.getId());
			restaurant.setName("Demo Kitchen");
			restaurant.setLat(28.6139);
			restaurant.setLng(77.2090);
			restaurant = restaurants.save(restaurant);

			MenuItem margherita = new MenuItem();
			margherita.setRestaurantId(restaurant.getId());
			margherita.setName("Margherita Pizza");
			margherita.setPrice(new BigDecimal("249.00"));
			margherita.setActive(true);
			menu.save(margherita);

			MenuItem paneerWrap = new MenuItem();
			paneerWrap.setRestaurantId(restaurant.getId());
			paneerWrap.setName("Paneer Wrap");
			paneerWrap.setPrice(new BigDecimal("179.00"));
			paneerWrap.setActive(true);
			menu.save(paneerWrap);

			User riderUser = new User();
			riderUser.setEmail("demo.rider@tomato.live");
			riderUser.setPasswordHash(passwords.encode("DemoRider@123"));
			riderUser.setRole(Role.RIDER);
			riderUser = users.save(riderUser);

			Rider rider = new Rider();
			rider.setUserId(riderUser.getId());
			rider.setCapacity(2);
			rider.setActiveDeliveries(0);
			rider.setStatus(RiderStatus.AVAILABLE);
			rider.setLastSeen(Instant.now());
			rider = riders.save(rider);

			RiderLocation location = new RiderLocation();
			location.setRiderId(rider.getId());
			location.setLat(28.6145);
			location.setLng(77.2088);
			location.setUpdatedAt(Instant.now());
			locations.save(location);
		};
	}
}
