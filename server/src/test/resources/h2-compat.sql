-- H2 2.x не знает PostgreSQL-тип timestamptz.
-- Объявляем его только в тестовой БД как домен над TIMESTAMP WITH TIME ZONE,
-- чтобы production-схема schema.sql выполнялась без изменений.
CREATE DOMAIN IF NOT EXISTS timestamptz AS TIMESTAMP WITH TIME ZONE;
