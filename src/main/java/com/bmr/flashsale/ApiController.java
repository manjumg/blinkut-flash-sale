package com.bmr.flashsale;

import jakarta.transaction.Transactional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.dao.DataIntegrityViolationException;
import java.time.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.security.MessageDigest;

@RestController
@RequestMapping("/api")
class ApiController {
 private final InventoryRepo inventory; private final ReservationRepo reservations; private final OrderRepo orders; private final OutboxRepo outbox; private final EvalUserRepo users;
 @Value("${app.eval-enabled:true}") boolean evalEnabled;
 @Value("${app.payment-secret}") String secret;
 @Value("${app.reservation-ttl-seconds:300}") long ttl;
 ApiController(InventoryRepo i,ReservationRepo r,OrderRepo o,OutboxRepo b,EvalUserRepo u){inventory=i;reservations=r;orders=o;outbox=b;users=u;}

 record SetupRequest(String store_id,String product_id,long stock,int users){}
 record ReserveRequest(String store_id,String product_id,int qty){}
 record CheckoutRequest(String reservation_id){}
 record PaymentRequest(String order_id,String payment_status){}
 @PostMapping("/eval/setup") @Transactional
 Map<String,Object> setup(@RequestBody SetupRequest req){
  if(!evalEnabled) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
  if(req.stock()<0 || req.users()<0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
  Inventory inv=inventory.findByStoreIdAndProductId(req.store_id(),req.product_id()).orElseGet(()->new Inventory(req.store_id(),req.product_id(),0));
  inv.stock=req.stock(); inv.reserved=0; inventory.save(inv);
  List<Map<String,String>> result=new ArrayList<>();
  for(int x=0;x<req.users();x++){String id="user-"+UUID.randomUUID();String token=UUID.randomUUID().toString();users.save(new EvalUser(id,token));result.add(Map.of("id",id,"token",token));}
  return Map.of("users",result);
 }

 @GetMapping("/stores/{storeId}/products")
 Map<String,Object> products(@PathVariable String storeId){
  List<Map<String,Object>> list=inventory.findAll().stream().filter(i->i.storeId.equals(storeId)).map(i->Map.<String,Object>of("product_id",i.productId,"available",Math.max(0,i.stock-i.reserved))).toList();
  return Map.of("store_id",storeId,"products",list);
 }

 @PostMapping("/cart/reserve") @Transactional
 ResponseEntity<?> reserve(@RequestBody ReserveRequest req){
  if(req.qty()<=0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"qty must be positive");
  int changed=inventory.reserve(req.store_id(),req.product_id(),req.qty());
  if(changed==0) {
   if(inventory.findByStoreIdAndProductId(req.store_id(),req.product_id()).isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"product/store not found");
   return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error","SOLD_OUT"));
  }
  Reservation r=new Reservation(); r.id=UUID.randomUUID().toString();r.storeId=req.store_id();r.productId=req.product_id();r.qty=req.qty();r.status="RESERVED";r.expiresAt=Instant.now().plusSeconds(ttl);reservations.save(r);
  event("InventoryReserved",r.productId,Map.of("reservation_id",r.id,"store_id",r.storeId,"product_id",r.productId,"qty",r.qty,"expires_at",r.expiresAt.toString()));
  return ResponseEntity.ok(Map.of("reservation_id",r.id));
 }

 @PostMapping("/checkout") @Transactional
 ResponseEntity<?> checkout(@RequestBody CheckoutRequest req,@RequestHeader(value="Idempotency-Key",required=false) String key){
  if(key==null || key.isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Idempotency-Key required");
  var existing=orders.findByIdempotencyKey(key); if(existing.isPresent()) return ResponseEntity.ok(orderDto(existing.get()));
  Reservation r=reservations.findById(req.reservation_id()).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"reservation not found"));
  if(!"RESERVED".equals(r.status)||r.expiresAt.isBefore(Instant.now())) throw new ResponseStatusException(HttpStatus.CONFLICT,"reservation expired or used");
  SaleOrder o=new SaleOrder();o.id=UUID.randomUUID().toString();o.reservationId=r.id;o.status="PAYMENT_PENDING";o.idempotencyKey=key;o.createdAt=Instant.now();orders.save(o);
  event("CheckoutStarted",r.productId,Map.of("order_id",o.id,"reservation_id",r.id));
  return ResponseEntity.accepted().body(orderDto(o));
 }

 @PostMapping("/payments/webhook") @Transactional
 Map<String,Object> webhook(@RequestHeader("X-Signature") String signature,@RequestBody String raw){
  verifySignature(signature,raw);
  // The mock webhook payload is JSON: {"order_id":"...","payment_status":"SUCCESS|FAILED"}
  try {
   com.fasterxml.jackson.databind.JsonNode n=new com.fasterxml.jackson.databind.ObjectMapper().readTree(raw);
   String orderId=n.path("order_id").asText();String status=n.path("payment_status").asText();
   SaleOrder o=orders.findById(orderId).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
   if("CONFIRMED".equals(o.status)||"FAILED".equals(o.status)) return Map.of("status",o.status);
   Reservation r=reservations.findById(o.reservationId).orElseThrow();
   if("SUCCESS".equals(status) && "RESERVED".equals(r.status) && r.expiresAt.isAfter(Instant.now())){
    if(inventory.confirm(r.storeId,r.productId,r.qty)==0) throw new ResponseStatusException(HttpStatus.CONFLICT,"inventory confirmation failed");
    r.status="CONFIRMED";o.status="CONFIRMED";o.paymentId="mock-"+UUID.randomUUID();event("OrderConfirmed",r.productId,Map.of("order_id",o.id,"reservation_id",r.id));
   } else {
    if("RESERVED".equals(r.status)){inventory.unreserve(r.storeId,r.productId,r.qty);r.status="RELEASED";}
    o.status="FAILED";event("OrderFailed",r.productId,Map.of("order_id",o.id,"reason","payment failed or reservation expired"));
   }
   reservations.save(r);orders.save(o);return Map.of("status",o.status);
  } catch(ResponseStatusException e){throw e;} catch(Exception e){throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"invalid webhook body");}
 }

 @GetMapping("/orders/{id}") Map<String,Object> getOrder(@PathVariable String id){return orderDto(orders.findById(id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND)));}
 private Map<String,Object> orderDto(SaleOrder o){return Map.of("id",o.id,"status",o.status);}
 private void event(String type,String key,Object payload){
  try {OutboxEvent e=new OutboxEvent();e.id=UUID.randomUUID().toString();e.aggregateKey=key;e.eventType=type;e.payload=new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(payload);e.createdAt=Instant.now();e.published=false;outbox.save(e);}catch(Exception ex){throw new IllegalStateException(ex);}
 }
 private void verifySignature(String header,String raw){
  try{
   String[] parts=header.split(",");String ts=parts[0].substring(2);String sig=parts[1].substring(3);
   long epoch=Long.parseLong(ts);if(Math.abs(Instant.now().getEpochSecond()-epoch)>300) throw new Exception("stale");
   Mac mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8),"HmacSHA256"));
   String expected=HexFormat.of().formatHex(mac.doFinal((ts+"."+raw).getBytes(StandardCharsets.UTF_8)));
   if(!MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),sig.getBytes(StandardCharsets.UTF_8))) throw new Exception("signature");
  }catch(Exception e){throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"invalid signature");}
 }
 @Scheduled(fixedDelay=5000) @Transactional void expireReservations(){
  for(Reservation r:reservations.findByStatusAndExpiresAtBefore("RESERVED",Instant.now())){
   inventory.unreserve(r.storeId,r.productId,r.qty);r.status="EXPIRED";reservations.save(r);event("ReservationExpired",r.productId,Map.of("reservation_id",r.id,"product_id",r.productId));
  }
 }
 @Scheduled(fixedDelay=1000) @Transactional void publishOutbox(){
  // Durable outbox polling. Kafka publisher can replace this local log publisher.
  for(OutboxEvent e:outbox.findTop100ByPublishedFalseOrderByCreatedAtAsc()){System.out.println("OUTBOX_EVENT "+e.eventType+" "+e.payload);e.published=true;outbox.save(e);}
 }
}
