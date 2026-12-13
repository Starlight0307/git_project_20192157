// =============================================================
// api/board.js : 게시판 API (Vercel 서버리스 함수 · 로컬 tools/board_server.js 가 같이 씀)
// Vercel 사이트(20192157-homepage 저장소)에서는 저장소 맨 위의 api/ 폴더가 됨
//   GET  /api/board          → 글 목록 (사진은 작은 썸네일만, 비밀번호 해시는 빼고)
//   GET  /api/board?id=글id  → 글 하나 전체 (사진·댓글 포함)
//   POST /api/board {action} → create · view · react · comment · delete
// 저장소: Vercel에 Upstash Redis(KV)를 연결하면 그 환경변수로 저장, 없으면 data/board.json 파일(로컬용)
// shortcut: 한 글을 읽고-고치고-쓰는 사이에 같은 글에 동시에 댓글이 달리면 하나가 빠질 수 있음, 사용자가 많아지면 댓글을 따로 저장할 것
// shortcut: 공지사항 '로그인 필요'는 화면에서만 막음(사이트 로그인이 브라우저 저장 방식이라 서버가 확인할 수 없음)
// =============================================================
const crypto = require('crypto');
const fs = require('fs');
const path = require('path');

const CATEGORIES = ['공지사항', '커뮤니티', '중고장터'];
const REACTIONS = ['👍', '❤️', '😂', '😮', '😢', '🔥'];
const MAX_PHOTOS = 3;
const MAX_PHOTO_CHARS = 400 * 1024;     // 사진 1장 (data URL 글자 수)
const MAX_THUMB_CHARS = 40 * 1024;
const HASH_KEY = 'board:posts';
const SEED_KEY = 'board:seeded';

// ---------- 저장소 ----------
const REDIS_URL = process.env.KV_REST_API_URL || process.env.UPSTASH_REDIS_REST_URL;
const REDIS_TOKEN = process.env.KV_REST_API_TOKEN || process.env.UPSTASH_REDIS_REST_TOKEN;

async function redis(...command) {
    const res = await fetch(REDIS_URL, {
        method: 'POST',
        headers: { Authorization: `Bearer ${REDIS_TOKEN}`, 'Content-Type': 'application/json' },
        body: JSON.stringify(command)
    });
    const data = await res.json().catch(() => ({}));
    if (!res.ok || data.error) throw new Error(`저장소 오류: ${data.error || res.status}`);
    return data.result;
}

const redisStore = {
    async all() {
        const flat = await redis('HGETALL', HASH_KEY) || [];
        const posts = [];
        for (let i = 1; i < flat.length; i += 2) posts.push(JSON.parse(flat[i]));
        return posts;
    },
    async get(id) { const v = await redis('HGET', HASH_KEY, id); return v ? JSON.parse(v) : null; },
    async put(post) { await redis('HSET', HASH_KEY, post.id, JSON.stringify(post)); },
    async del(id) { return (await redis('HDEL', HASH_KEY, id)) > 0; },
    async claimSeed() { return (await redis('SET', SEED_KEY, '1', 'NX')) === 'OK'; }
};

const BOARD_FILE = path.join(__dirname, '..', 'data', 'board.json');
const readFile = () => { try { return JSON.parse(fs.readFileSync(BOARD_FILE, 'utf8')); } catch { return { posts: {}, seeded: false }; } };
function writeFile(data) {
    fs.mkdirSync(path.dirname(BOARD_FILE), { recursive: true });
    fs.writeFileSync(BOARD_FILE + '.tmp', JSON.stringify(data));
    fs.renameSync(BOARD_FILE + '.tmp', BOARD_FILE);   // 쓰는 도중 꺼져도 기존 글이 깨지지 않게
}
const fileStore = {
    async all() { return Object.values(readFile().posts || {}); },
    async get(id) { return readFile().posts?.[id] || null; },
    async put(post) { const d = readFile(); (d.posts ||= {})[post.id] = post; writeFile(d); },
    async del(id) { const d = readFile(); if (!d.posts?.[id]) return false; delete d.posts[id]; writeFile(d); return true; },
    async claimSeed() { const d = readFile(); if (d.seeded) return false; d.seeded = true; writeFile(d); return true; }
};

const store = REDIS_URL && REDIS_TOKEN ? redisStore : fileStore;

// ---------- 도우미 ----------
const newId = () => Date.now().toString(36) + crypto.randomBytes(4).toString('hex');
const hashPassword = (id, password) => crypto.createHash('sha256').update(`${id}:${password}`).digest('hex');
const text = (v, max) => typeof v === 'string' && v.trim().length > 0 && v.trim().length <= max ? v.trim() : null;
const isPhoto = (v, max) => typeof v === 'string' && v.length <= max && /^data:image\/(jpeg|png|webp);base64,[A-Za-z0-9+/=]+$/.test(v);

class BadRequest extends Error { constructor(message, status = 400) { super(message); this.status = status; } }

// 밖으로 보내는 글: 비밀번호 해시는 절대 안 보냄
function publicPost({ passwordHash, ...post }) { return post; }
function summary(post) {
    const { images, comments, ...rest } = publicPost(post);
    return { ...rest, imageCount: (images || []).length, commentCount: (comments || []).length };
}

async function mustGet(id) {
    const post = typeof id === 'string' && await store.get(id);
    if (!post) throw new BadRequest('글을 찾을 수 없어요. 이미 삭제됐을 수 있어요.', 404);
    return post;
}

function samplePosts() {
    const now = Date.now(), DAY = 86400000;
    const make = (category, title, content, author, ago, extra = {}) => {
        const id = newId();
        return { id, category, title, content, author, price: '', images: [], thumb: '', passwordHash: hashPassword(id, crypto.randomBytes(8).toString('hex')),
            createdAt: now - ago, views: 0, reactions: {}, comments: [], ...extra };
    };
    return [
        make('공지사항', 'PROJECT_TELEMETRY 게시판 오픈 안내 🏁', 'F1 팬 여러분 반갑습니다!\n공지사항 · 커뮤니티 · 중고장터 게시판을 열었어요.\n욕설·광고 글은 삭제될 수 있어요.', '운영자', 3 * DAY, { views: 21, reactions: { '👍': 4, '🔥': 2 } }),
        make('커뮤니티', '이번 시즌 챔피언 누가 될까요?', '후반기 페이스 보면 끝까지 모르겠네요. 다들 예상 한 번씩 남겨 주세요!', 'TifosiKR', 2 * DAY,
            { views: 9, reactions: { '😮': 1 }, comments: [{ id: newId(), author: 'Box_Box', content: '전 아직 맥라렌에 걸어요 🧡', createdAt: now - 2 * DAY + 3600000 }] }),
        make('중고장터', '페라리 팀 캡 (정품, 1회 착용) 팝니다', '사이즈 프리, 박스 보관했어요. 직거래 선호합니다.', 'ScuderiaFan', 5 * 3600000, { views: 4, price: '35,000원', reactions: { '❤️': 2 } })
    ];
}

// ---------- 동작 ----------
const actions = {
    async create(body) {
        const p = body.post || {};
        const category = CATEGORIES.includes(p.category) ? p.category : null;
        const author = text(p.author, 12), title = text(p.title, 60), content = text(p.content, 2000);
        const password = typeof p.password === 'string' && p.password.length >= 4 && p.password.length <= 20 ? p.password : null;
        if (!category || !author || !title || !content || !password) throw new BadRequest('게시판·닉네임·제목·내용·비밀번호(4~20자)를 확인해 주세요.');
        const market = category === '중고장터';
        const price = market ? text(p.price, 20) : '';
        if (market && !price) throw new BadRequest('판매 가격을 입력해 주세요.');
        const images = market && Array.isArray(p.images) ? p.images : [];
        if (images.length > MAX_PHOTOS || !images.every(img => isPhoto(img, MAX_PHOTO_CHARS))) throw new BadRequest(`사진은 ${MAX_PHOTOS}장까지, 한 장에 300KB 정도까지 올릴 수 있어요.`);
        const thumb = images.length && isPhoto(p.thumb, MAX_THUMB_CHARS) ? p.thumb : '';
        const id = newId();
        const post = { id, category, author, title, content, price, images, thumb, passwordHash: hashPassword(id, password),
            createdAt: Date.now(), views: 0, reactions: {}, comments: [] };
        await store.put(post);
        return { post: publicPost(post) };
    },
    async view(body) {
        const post = await mustGet(body.id);
        post.views = (post.views || 0) + 1;
        await store.put(post);
        return { post: publicPost(post) };
    },
    async react(body) {
        const post = await mustGet(body.id);
        if (!REACTIONS.includes(body.emoji) || ![1, -1].includes(body.delta)) throw new BadRequest('알 수 없는 반응이에요.');
        post.reactions = post.reactions || {};
        post.reactions[body.emoji] = Math.max(0, (post.reactions[body.emoji] || 0) + body.delta);
        await store.put(post);
        return { post: publicPost(post) };
    },
    async comment(body) {
        const post = await mustGet(body.id);
        const author = text(body.author, 12), content = text(body.content, 300);
        if (!author || !content) throw new BadRequest('닉네임과 댓글 내용(300자 이내)을 입력해 주세요.');
        (post.comments = post.comments || []).push({ id: newId(), author, content, createdAt: Date.now() });
        await store.put(post);
        return { post: publicPost(post) };
    },
    async delete(body) {
        const post = await mustGet(body.id);
        if (typeof body.password !== 'string' || hashPassword(post.id, body.password) !== post.passwordHash) throw new BadRequest('비밀번호가 맞지 않아요.', 403);
        await store.del(post.id);
        return { ok: true };
    }
};

// Vercel 함수 형태 (req.query, req.body 는 Vercel이 채워 줌 / 로컬 서버도 같은 모양으로 넘겨 줌)
module.exports = async function handler(req, res) {
    res.setHeader('Cache-Control', 'no-store');
    try {
        if (req.method === 'GET') {
            if (req.query?.id) return res.status(200).json({ post: publicPost(await mustGet(String(req.query.id))) });
            if (await store.claimSeed()) for (const post of samplePosts()) await store.put(post);
            const posts = (await store.all()).map(summary);
            return res.status(200).json({ posts });
        }
        if (req.method !== 'POST') return res.status(405).json({ error: 'GET, POST만 돼요.' });
        const body = typeof req.body === 'string' ? JSON.parse(req.body || '{}') : (req.body || {});
        const action = Object.hasOwn(actions, body.action) ? actions[body.action] : null;
        if (!action) throw new BadRequest('알 수 없는 요청이에요.');
        return res.status(200).json(await action(body));
    } catch (error) {
        if (error instanceof BadRequest) return res.status(error.status).json({ error: error.message });
        if (error instanceof SyntaxError) return res.status(400).json({ error: 'JSON 형식이 아니에요.' });
        console.error('board api error:', error);
        const noStore = !REDIS_URL && process.env.VERCEL;
        return res.status(500).json({ error: noStore ? '게시판 저장소(Upstash Redis)가 아직 연결되지 않았어요.' : '서버 오류로 처리하지 못했어요.' });
    }
};
