package com.eventflow.controller;

import com.eventflow.entity.Event;
import com.eventflow.entity.EventCategory;
import com.eventflow.entity.TicketTier;
import com.eventflow.entity.User;
import com.eventflow.entity.enums.EventStatus;
import com.eventflow.repository.EventCategoryRepository;
import com.eventflow.repository.EventRepository;
import com.eventflow.repository.TicketTierRepository;
import com.eventflow.repository.UserRepository;
import com.eventflow.repository.jdbc.EventAnalyticsJdbcRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class TicketInventoryConcurrencyIntegrationTest {

    @Autowired
    private EventAnalyticsJdbcRepository jdbcRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private EventRepository eventRepository;

    @Autowired
    private EventCategoryRepository categoryRepository;

    @Autowired
    private TicketTierRepository ticketTierRepository;

    @Test
    void simultaneousBookingsShouldPreventOverselling() throws InterruptedException {
        User organizer = new User();
        organizer.setEmail("conc-org-" + UUID.randomUUID() + "@example.com");
        organizer.setPasswordHash("hashed");
        organizer.setFullName("Concurrency Organizer");
        organizer = userRepository.save(organizer);

        EventCategory category = new EventCategory();
        category.setName("Tech " + UUID.randomUUID());
        category.setSlug("tech-" + UUID.randomUUID());
        category = categoryRepository.save(category);

        Event event = new Event();
        event.setTitle("Concurrency Test Event");
        event.setSlug("conc-event-" + UUID.randomUUID());
        event.setDescription("Testing simultaneous bookings");
        event.setCategory(category);
        event.setStartTime(LocalDateTime.now().plusDays(10));
        event.setEndTime(LocalDateTime.now().plusDays(11));
        event.setStatus(EventStatus.PUBLISHED);
        event.setOrganizer(organizer);
        event = eventRepository.save(event);

        TicketTier tier = new TicketTier();
        tier.setEvent(event);
        tier.setName("Limited VIP");
        tier.setPrice(new BigDecimal("99.00"));
        tier.setCapacity(5);
        tier.setSoldCount(0);
        tier = ticketTierRepository.save(tier);

        final Long tierId = tier.getId();
        int threadCount = 12;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch readyLatch = new CountDownLatch(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(threadCount);

        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger failureCount = new AtomicInteger(0);

        for (int i = 0; i < threadCount; i++) {
            executor.submit(() -> {
                readyLatch.countDown();
                try {
                    startLatch.await();
                    int updated = jdbcRepository.reserveTicketTierInventory(tierId, 1);
                    if (updated == 1) {
                        successCount.incrementAndGet();
                    } else {
                        failureCount.incrementAndGet();
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        assertThat(readyLatch.await(5, TimeUnit.SECONDS)).isTrue();
        startLatch.countDown();
        assertThat(doneLatch.await(10, TimeUnit.SECONDS)).isTrue();
        executor.shutdown();

        assertThat(successCount.get()).isEqualTo(5);
        assertThat(failureCount.get()).isEqualTo(7);
        assertThat(jdbcRepository.findRemainingCapacity(tierId)).isEqualTo(0);

        // Verify release restores capacity
        int released = jdbcRepository.releaseTicketTierInventory(tierId, 2);
        assertThat(released).isEqualTo(1);
        assertThat(jdbcRepository.findRemainingCapacity(tierId)).isEqualTo(2);

        List<EventAnalyticsJdbcRepository.EventRevenueSummary> summaries =
                jdbcRepository.findEventRevenueSummaries(10);
        assertThat(summaries).isNotEmpty();
    }
}
