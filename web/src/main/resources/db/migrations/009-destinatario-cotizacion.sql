-- Mantiene los destinatarios históricos y permite un nombre libre por cotización.
ALTER TABLE cotizaciones ADD COLUMN destinatario VARCHAR(120) NULL;
