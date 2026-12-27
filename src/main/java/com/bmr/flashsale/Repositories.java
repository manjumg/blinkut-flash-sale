package com.bmr.flashsale;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import java.util.*;
interface InventoryRepo extends JpaRepository<Inventory,Long> {
 Optional<Inventory> findByStoreIdAndProductId(String storeId,String productId);
 @Modifying @Query("update Inventory i set i.reserved=i.reserved + :q where i.storeId=:s and i.productId=:p and (i.stock-i.reserved)>=:q")
 int reserve(@Param("s") String s,@Param("p") String p,@Param("q") long q);
 @Modifying @Query("update Inventory i set i.reserved=i.reserved - :q where i.storeId=:s and i.productId=:p and i.reserved>=:q")
 int unreserve(@Param("s") String s,@Param("p") String p,@Param("q") long q);
 @Modifying @Query("update Inventory i set i.stock=i.stock-:q, i.reserved=i.reserved-:q where i.storeId=:s and i.productId=:p and i.stock>=:q and i.reserved>=:q")
 int confirm(@Param("s") String s,@Param("p") String p,@Param("q") long q);
}
interface ReservationRepo extends JpaRepository<Reservation,String> { List<Reservation> findByStatusAndExpiresAtBefore(String status, java.time.Instant now); }
interface OrderRepo extends JpaRepository<SaleOrder,String> { Optional<SaleOrder> findByIdempotencyKey(String key); }
interface OutboxRepo extends JpaRepository<OutboxEvent,String> { List<OutboxEvent> findTop100ByPublishedFalseOrderByCreatedAtAsc(); }
interface EvalUserRepo extends JpaRepository<EvalUser,String> {}
