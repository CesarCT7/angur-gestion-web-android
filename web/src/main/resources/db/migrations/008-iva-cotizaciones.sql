-- Ejecutar en la base administrativa de Angur. Las partidas existentes quedan sin IVA registrado.
ALTER TABLE cotizacion_partidas
    ADD COLUMN iva DECIMAL(13, 2) NULL,
    ADD CONSTRAINT chk_cotizacion_partida_iva CHECK (iva >= 0);

ALTER TABLE venta_partidas
    ADD COLUMN iva DECIMAL(13, 2) NULL,
    ADD CONSTRAINT chk_venta_partida_iva CHECK (iva >= 0);
