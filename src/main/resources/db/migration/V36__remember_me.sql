-- 기기에 로그인 유지(Spring Security 의 persistent remember-me 표 모양 그대로)
create table persistent_logins (
    username  varchar(64) not null,
    series    varchar(64) primary key,
    token     varchar(64) not null,
    last_used timestamp   not null
);
create index persistent_logins_username on persistent_logins (username);
