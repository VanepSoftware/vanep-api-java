-- client.rating could drift from real ratings in two ways: PATCH /api/clients/{token}
-- previously allowed setting rating directly (removed in VAN-148), and deleting the last
-- client_rating wrote 5.00 instead of null (while ClientRatingSeeder did not recalculate
-- the average). Recalculate every client from existing ratings; clients without ratings
-- stay null.
--
-- Soft-deleted client_driver links remain excluded, matching ClientRatingRepository AVG
-- queries that traverse ClientDriverModel (@SoftDelete).

update client cliente
set rating = (
    select round(avg(avaliacao.rating), 2)
    from client_rating avaliacao
    join client_driver vinculo on vinculo.id = avaliacao.client_driver_id
    where vinculo.client_id = cliente.id
      and vinculo.deleted_at is null
);
