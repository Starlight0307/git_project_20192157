// =============================================================
// api/board.js : 게시판 API (Vercel 서버리스 함수 · 로컬 tools/board_server.js 가 같이 씀)
// Vercel 사이트(20192157-homepage 저장소)에서는 저장소 맨 위의 api/ 폴더가 됨
//   GET  /api/board          → 글 목록 (사진은 작은 썸네일만)
//   GET  /api/board?id=글id  → 글 하나 전체 (사진·댓글 포함)
//   POST /api/board {action} → create · view · react · comment · delete
// 저장: Supabase(Postgres). 표는 직접 못 건드리고 supabase/board.sql 의 함수(board_*)로만 다룸
//   - 글 비밀번호는 DB 가 bcrypt 로 암호화해 저장, 밖으로 안 나옴
//   - 공지사항 쓰기는 로그인 회원만, 관리자는 비밀번호 없이 삭제 (accessToken 으로 DB 가 확인)
// =============================================================
// 주소와 anon key 는 공개용 값 (script/common.js 와 같음)
const SUPABASE_URL = process.env.SUPABASE_URL || 'https://qqzlqncqmlvvuyouptgd.supabase.co';
const SUPABASE_ANON_KEY = process.env.SUPABASE_ANON_KEY || 'eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6InFxemxxbmNxbWx2dnV5b3VwdGdkIiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTcyMDAyODQsImV4cCI6MjExMjc3NjI4NH0.FxNJDrpH3xlQ0lof_gl2Sg6_2tS8jVBsHyCRNL3wDcg';

const CATEGORIES = ['공지사항', '커뮤니티', '중고장터'];
const MAX_PHOTOS = 3;
const MAX_PHOTO_CHARS = 400 * 1024;     // 사진 1장 (data URL 글자 수)
const MAX_THUMB_CHARS = 40 * 1024;

class BadRequest extends Error { constructor(message, status = 400) { super(message); this.status = status; } }

// Supabase 함수 호출. 로그인 토큰이 있으면 그 회원으로, 없으면 손님(anon)으로 부름
async function rpc(name, args, accessToken) {
    const res = await fetch(`${SUPABASE_URL}/rest/v1/rpc/${name}`, {
        method: 'POST',
        headers: { apikey: SUPABASE_ANON_KEY, Authorization: `Bearer ${accessToken || SUPABASE_ANON_KEY}`, 'Content-Type': 'application/json' },
        body: JSON.stringify(args)
    });
    const data = await res.json().catch(() => ({}));
    if (res.status === 401) throw new BadRequest('로그인이 만료됐어요. 다시 로그인해 주세요.', 401);
    if (data?.code === 'P0001') throw new BadRequest(data.message);          // 함수가 일부러 낸 안내 문구
    if (data?.code === '23514') throw new BadRequest('입력한 내용이 너무 길거나 형식이 맞지 않아요.');
    if (!res.ok) throw new Error(`Supabase 오류: ${data?.message || res.status}`);
    return data;
}

const text = (v, max) => typeof v === 'string' && v.trim().length > 0 && v.trim().length <= max ? v.trim() : null;
const isPhoto = (v, max) => typeof v === 'string' && v.length <= max && /^data:image\/(jpeg|png|webp);base64,[A-Za-z0-9+/=]+$/.test(v);
const token = (body) => typeof body.accessToken === 'string' ? body.accessToken : null;

// ---------- 동작 ----------
const actions = {
    // 화면에 바로 알려 주려고 먼저 확인 (DB 함수도 같은 규칙을 다시 확인함)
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
        const post = await rpc('board_create', { p_category: category, p_author: author, p_title: title, p_content: content,
            p_price: price || '', p_images: images, p_thumb: thumb, p_password: password }, token(body));
        return { post };
    },
    async view(body) { return { post: await rpc('board_view', { p_id: String(body.id) }) }; },
    async react(body) { return { post: await rpc('board_react', { p_id: String(body.id), p_emoji: body.emoji, p_delta: body.delta }) }; },
    async comment(body) {
        const author = text(body.author, 12), content = text(body.content, 300);
        if (!author || !content) throw new BadRequest('닉네임과 댓글 내용(300자 이내)을 입력해 주세요.');
        return { post: await rpc('board_comment', { p_id: String(body.id), p_author: author, p_content: content }) };
    },
    // 관리자는 비밀번호 없이 삭제 (관리자인지는 DB 가 로그인 토큰으로 확인)
    async delete(body) {
        return rpc('board_delete', { p_id: String(body.id), p_password: typeof body.password === 'string' ? body.password : null }, token(body));
    }
};

// Vercel 함수 형태 (req.query, req.body 는 Vercel이 채워 줌 / 로컬 서버도 같은 모양으로 넘겨 줌)
module.exports = async function handler(req, res) {
    res.setHeader('Cache-Control', 'no-store');
    try {
        if (req.method === 'GET') {
            if (req.query?.id) return res.status(200).json({ post: await rpc('board_get', { p_id: String(req.query.id) }) });
            return res.status(200).json({ posts: await rpc('board_list', {}) });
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
        return res.status(500).json({ error: '서버 오류로 처리하지 못했어요.' });
    }
};
