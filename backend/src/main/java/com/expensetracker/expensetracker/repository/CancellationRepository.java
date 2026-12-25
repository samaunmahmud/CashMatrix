package com.expensetracker.expensetracker.repository;

import com.expensetracker.expensetracker.model.CalendarEvent;
import com.expensetracker.expensetracker.model.Cancellation;
import com.expensetracker.expensetracker.model.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface CancellationRepository extends JpaRepository<Cancellation, Long> {

    /** Newest first: the latest cancellation of a thing is the one being checked. */
    List<Cancellation> findByUserOrderByCancelledOnDesc(User user);

    Optional<Cancellation> findByIdAndUser(Long id, User user);

    /**
     * Unlinks the cancellations pointing at a calendar entry that is about to be deleted.
     *
     * <p>Unlinked rather than deleted: a cancellation is somebody's record that they cancelled, and
     * it has to outlive the diary entry. Deleting a reminder is housekeeping; deleting the evidence
     * is not the same act, and the app should not do the second while being asked for the first.
     */
    @Modifying
    @Query("update Cancellation c set c.event = null where c.event = :event")
    void unlinkEvent(CalendarEvent event);
}
