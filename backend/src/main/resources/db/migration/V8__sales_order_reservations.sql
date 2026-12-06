ALTER TABLE "SalesOrders" ADD COLUMN "ReservationState" varchar(16)
    CHECK ("ReservationState" IN ('NONE', 'RESERVED'));

CREATE TABLE "SalesOrderReservations" (
    "TenantId" uuid NOT NULL,
    "OrderId" uuid NOT NULL,
    "BalanceId" uuid NOT NULL,
    "Quantity" integer NOT NULL CHECK ("Quantity" > 0),
    PRIMARY KEY ("TenantId", "OrderId", "BalanceId")
);
