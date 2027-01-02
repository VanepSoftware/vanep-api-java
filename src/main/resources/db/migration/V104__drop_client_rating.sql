-- O responsável não é avaliado no Vanep. driver_rating continua.
drop table client_rating;

alter table client drop column rating;
