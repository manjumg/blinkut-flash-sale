package com.bmr.flashsale;
import jakarta.persistence.*;
import java.time.Instant;

@Entity @Table(name="inventory", uniqueConstraints=@UniqueConstraint(columnNames={"storeId","productId"}))
class Inventory {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id;
 String storeId; String productId; long stock; long reserved;
 protected Inventory(){}
 Inventory(String s,String p,long n){storeId=s;productId=p;stock=n;reserved=0;}
}
@Entity
class Reservation {
 @Id String id; String storeId; String productId; int qty; String status; Instant expiresAt; String userId;
 protected Reservation(){}
}
@Entity
class SaleOrder {
 @Id String id; String reservationId; String status; String idempotencyKey; String paymentId; Instant createdAt;
 protected SaleOrder(){}
}
@Entity
class OutboxEvent {
 @Id String id; String aggregateKey; String eventType; @Column(length=10000) String payload; Instant createdAt; boolean published;
 protected OutboxEvent(){}
}
@Entity
class EvalUser {
 @Id String id; String token; protected EvalUser(){} EvalUser(String id,String token){this.id=id;this.token=token;}
}
