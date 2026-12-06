-- Market (T09) publishes with `market-service` today (market.messaging.producer in tpi-market),
-- while contratos-kafka v11 names `tema-09-market-service`. The catalog contract accepts both, so
-- a catalog declared with the current configuration is not sent to the dead letter topic.
INSERT INTO administration.parameter_catalog_producer (owner_microservice, producer) VALUES
    ('T09_MARKET', 'market-service')
ON CONFLICT (owner_microservice, producer) DO NOTHING;
