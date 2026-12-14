-- =============================================================
-- 게시판을 Supabase(Postgres)에 저장하는 설정. Supabase 대시보드 > SQL Editor 에서 한 번 실행.
-- 표(board_posts)는 직접 읽고 쓸 수 없게 막고(RLS, 정책 없음), 아래 함수들로만 다룸.
-- 함수가 규칙을 직접 확인하므로 누가 api 를 거치지 않고 불러도 안전함:
--   · 글 비밀번호는 bcrypt 로 암호화해 저장하고 밖으로 내보내지 않음
--   · 공지사항은 로그인한 회원만 씀 (auth.uid())
--   · 관리자(board_admins 에 이메일이 있는 회원)는 비밀번호 없이 아무 글이나 삭제
-- =============================================================
create extension if not exists pgcrypto with schema extensions;

create table if not exists public.board_posts (
    id text primary key default (to_char(clock_timestamp(), 'YYYYMMDDHH24MISSUS') || substr(md5(random()::text), 1, 6)),
    category text not null check (category in ('공지사항', '커뮤니티', '중고장터')),
    author text not null check (char_length(author) between 1 and 12),
    title text not null check (char_length(title) between 1 and 60),
    content text not null check (char_length(content) between 1 and 2000),
    price text not null default '' check (char_length(price) <= 20),
    images jsonb not null default '[]' check (jsonb_typeof(images) = 'array' and jsonb_array_length(images) <= 3 and pg_column_size(images) < 1400000),
    thumb text not null default '' check (char_length(thumb) <= 41000),
    password_hash text not null,
    user_id uuid references auth.users on delete set null,
    created_at timestamptz not null default now(),
    views int not null default 0,
    reactions jsonb not null default '{}',
    comments jsonb not null default '[]'
);
alter table public.board_posts enable row level security;

create table if not exists public.board_admins (email text primary key);
alter table public.board_admins enable row level security;

-- 화면이 쓰는 모양(createdAt 은 ms 숫자)으로 바꿈. 비밀번호 해시는 절대 넣지 않음
create or replace function public.board_post_json(p public.board_posts, p_full boolean)
returns jsonb language sql stable set search_path = public as $$
    select jsonb_build_object(
        'id', p.id, 'category', p.category, 'author', p.author, 'title', p.title, 'content', p.content,
        'price', p.price, 'thumb', p.thumb, 'views', p.views, 'reactions', p.reactions,
        'createdAt', (extract(epoch from p.created_at) * 1000)::bigint
    ) || case when p_full
        then jsonb_build_object('images', p.images, 'comments', p.comments)
        else jsonb_build_object('imageCount', jsonb_array_length(p.images), 'commentCount', jsonb_array_length(p.comments))
    end;
$$;

create or replace function public.board_is_admin()
returns boolean language sql stable security definer set search_path = public as $$
    select exists (
        select 1 from board_admins a join auth.users u on lower(u.email) = lower(a.email)
        where u.id = auth.uid() and u.email_confirmed_at is not null
    );
$$;

create or replace function public.board_list()
returns jsonb language sql stable security definer set search_path = public as $$
    select coalesce(jsonb_agg(board_post_json(p, false) order by p.created_at desc), '[]') from board_posts p;
$$;

create or replace function public.board_get(p_id text)
returns jsonb language plpgsql stable security definer set search_path = public as $$
declare r board_posts;
begin
    select * into r from board_posts where id = p_id;
    if not found then raise exception '글을 찾을 수 없어요. 이미 삭제됐을 수 있어요.'; end if;
    return board_post_json(r, true);
end $$;

create or replace function public.board_create(p_category text, p_author text, p_title text, p_content text,
    p_price text, p_images jsonb, p_thumb text, p_password text)
returns jsonb language plpgsql security definer set search_path = public, extensions as $$
declare r board_posts;
begin
    if p_category = '공지사항' and auth.uid() is null then raise exception '공지사항은 로그인 후 쓸 수 있어요.'; end if;
    if p_password is null or char_length(p_password) not between 4 and 20 then raise exception '비밀번호는 4~20자로 정해 주세요.'; end if;
    if p_category = '중고장터' and coalesce(trim(p_price), '') = '' then raise exception '판매 가격을 입력해 주세요.'; end if;
    insert into board_posts (category, author, title, content, price, images, thumb, password_hash, user_id)
    values (p_category, trim(p_author), trim(p_title), trim(p_content),
            case when p_category = '중고장터' then trim(p_price) else '' end,
            case when p_category = '중고장터' then coalesce(p_images, '[]') else '[]' end,
            case when p_category = '중고장터' then coalesce(p_thumb, '') else '' end,
            crypt(p_password, gen_salt('bf')), auth.uid())
    returning * into r;
    return board_post_json(r, true);
end $$;

create or replace function public.board_view(p_id text)
returns jsonb language plpgsql security definer set search_path = public as $$
declare r board_posts;
begin
    update board_posts set views = views + 1 where id = p_id returning * into r;
    if not found then raise exception '글을 찾을 수 없어요. 이미 삭제됐을 수 있어요.'; end if;
    return board_post_json(r, true);
end $$;

create or replace function public.board_react(p_id text, p_emoji text, p_delta int)
returns jsonb language plpgsql security definer set search_path = public as $$
declare r board_posts;
begin
    if p_emoji not in ('👍', '❤️', '😂', '😮', '😢', '🔥') or p_delta not in (1, -1) then raise exception '알 수 없는 반응이에요.'; end if;
    update board_posts
       set reactions = reactions || jsonb_build_object(p_emoji, greatest(0, coalesce((reactions ->> p_emoji)::int, 0) + p_delta))
     where id = p_id returning * into r;
    if not found then raise exception '글을 찾을 수 없어요. 이미 삭제됐을 수 있어요.'; end if;
    return board_post_json(r, true);
end $$;

create or replace function public.board_comment(p_id text, p_author text, p_content text)
returns jsonb language plpgsql security definer set search_path = public as $$
declare r board_posts;
begin
    if coalesce(char_length(trim(p_author)), 0) not between 1 and 12 or coalesce(char_length(trim(p_content)), 0) not between 1 and 300 then
        raise exception '닉네임과 댓글 내용(300자 이내)을 입력해 주세요.';
    end if;
    -- 행 하나를 한 번에 고치므로 동시에 달린 댓글도 빠지지 않음
    update board_posts
       set comments = comments || jsonb_build_array(jsonb_build_object(
           'id', to_char(clock_timestamp(), 'YYYYMMDDHH24MISSUS') || substr(md5(random()::text), 1, 6),
           'author', trim(p_author), 'content', trim(p_content),
           'createdAt', (extract(epoch from now()) * 1000)::bigint))
     where id = p_id returning * into r;
    if not found then raise exception '글을 찾을 수 없어요. 이미 삭제됐을 수 있어요.'; end if;
    return board_post_json(r, true);
end $$;

-- 글 비밀번호가 맞거나, 관리자면 삭제
create or replace function public.board_delete(p_id text, p_password text)
returns jsonb language plpgsql security definer set search_path = public, extensions as $$
declare h text;
begin
    select password_hash into h from board_posts where id = p_id;
    if not found then raise exception '글을 찾을 수 없어요. 이미 삭제됐을 수 있어요.'; end if;
    if not board_is_admin() and (p_password is null or crypt(p_password, h) <> h) then
        raise exception '비밀번호가 맞지 않아요.';
    end if;
    delete from board_posts where id = p_id;
    return jsonb_build_object('ok', true);
end $$;

-- 함수만 부를 수 있게 (표 직접 접근은 RLS 로 막혀 있음)
revoke all on function public.board_post_json(public.board_posts, boolean) from public, anon, authenticated;
grant execute on function public.board_is_admin(), public.board_list(), public.board_get(text),
    public.board_create(text, text, text, text, text, jsonb, text, text), public.board_view(text),
    public.board_react(text, text, int), public.board_comment(text, text, text), public.board_delete(text, text)
    to anon, authenticated;

-- 처음 글 (예전 게시판의 안내 글들)
insert into public.board_posts (category, author, title, content, price, password_hash, created_at, views, reactions, comments)
select * from (values
    ('공지사항', '운영자', 'PROJECT_TELEMETRY 게시판 오픈 안내 🏁', E'F1 팬 여러분 반갑습니다!\n공지사항 · 커뮤니티 · 중고장터 게시판을 열었어요.\n욕설·광고 글은 삭제될 수 있어요.', '',
        extensions.crypt(gen_random_uuid()::text, extensions.gen_salt('bf')), now() - interval '3 days', 21, '{"👍": 4, "🔥": 2}'::jsonb, '[]'::jsonb),
    ('커뮤니티', 'TifosiKR', '이번 시즌 챔피언 누가 될까요?', '후반기 페이스 보면 끝까지 모르겠네요. 다들 예상 한 번씩 남겨 주세요!', '',
        extensions.crypt(gen_random_uuid()::text, extensions.gen_salt('bf')), now() - interval '2 days', 9, '{"😮": 1}'::jsonb,
        jsonb_build_array(jsonb_build_object('id', 'seed1', 'author', 'Box_Box', 'content', '전 아직 맥라렌에 걸어요 🧡', 'createdAt', (extract(epoch from now() - interval '47 hours') * 1000)::bigint))),
    ('중고장터', 'ScuderiaFan', '페라리 팀 캡 (정품, 1회 착용) 팝니다', '사이즈 프리, 박스 보관했어요. 직거래 선호합니다.', '35,000원',
        extensions.crypt(gen_random_uuid()::text, extensions.gen_salt('bf')), now() - interval '5 hours', 4, '{"❤️": 2}'::jsonb, '[]'::jsonb)
) v where not exists (select 1 from public.board_posts);

-- 관리자 계정 (이 이메일로 가입·인증한 회원)
insert into public.board_admins (email) values ('hui.hwang00@gmail.com') on conflict do nothing;
