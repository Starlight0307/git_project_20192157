// ==================== //
// 게시판 (board.html) — 공지사항 · 커뮤니티 · 중고장터, 댓글 · 반응 · 중고장터 사진
// ==================== //
// 글은 서버(api/board.js)를 거쳐 Supabase 에 저장돼 접속한 모든 사람이 함께 봄 (supabase/board.sql)
//  - 로그인 회원은 공지사항을 쓸 수 있고, 관리자는 남의 글도 비밀번호 없이 삭제
// 브라우저에는 '내가 누른 반응 · 닉네임' 같은 개인 기록만 남김
(() => {
    const API_URL = '/api/board';
    const REACTED_KEY = 'f1BoardReacted';     // { 글id: ['👍', ...] } 내가 누른 반응
    const VIEWED_KEY = 'f1BoardViewed';
    const NICK_KEY = 'f1BoardNickname';
    const REACTIONS = ['👍', '❤️', '😂', '😮', '😢', '🔥'];
    // 주소의 ?cat= 값 ↔ 게시판 이름 (메뉴 링크는 영어 값을 씀)
    const CAT_PARAM = { notice: '공지사항', community: '커뮤니티', market: '중고장터' };
    const isLoggedIn = () => localStorage.getItem('f1_logged_in') === 'true';
    const reactionTotal = (p) => Object.values(p.reactions || {}).reduce((a, b) => a + b, 0);
    const PAGE_SIZE = 8;
    const MAX_PHOTOS = 3;
    const PHOTO_SIZE = 900;      // 긴 변을 이 크기(px)로 줄여 저장
    const THUMB_SIZE = 240;      // 목록 썸네일
    const isPhoto = (src) => typeof src === 'string' && src.startsWith('data:image/');
    const DAY = 24 * 60 * 60 * 1000;

    const $ = (id) => document.getElementById(id);
    const els = {
        tabs: $('cmTabs'), search: $('cmSearch'), sort: $('cmSort'), writeBtn: $('cmWriteBtn'),
        status: $('cmStatus'), list: $('cmList'), empty: $('cmEmpty'), pagination: $('cmPagination'),
        writeDialog: $('cmWriteDialog'), writeForm: $('cmWriteForm'), writeError: $('cmWriteError'),
        author: $('cmAuthor'), password: $('cmPassword'), category: $('cmCategory'),
        title: $('cmTitle'), content: $('cmContent'), contentCount: $('cmContentCount'),
        priceRow: $('cmPriceRow'), price: $('cmPrice'), detailPrice: $('cmDetailPrice'),
        listView: $('cmListView'), detail: $('cmDetail'), back: $('cmBackBtn'), board: $('cmBoard'),
        detailImages: $('cmDetailImages'), photoRow: $('cmPhotoRow'), photos: $('cmPhotos'), photoPreview: $('cmPhotoPreview'),
        detailCategory: $('cmDetailCategory'), detailTitle: $('cmDetailTitle'),
        detailMeta: $('cmDetailMeta'), detailContent: $('cmDetailContent'),
        reactions: $('cmReactions'),
        deleteToggle: $('cmDeleteToggle'), deleteForm: $('cmDeleteForm'),
        deletePassword: $('cmDeletePassword'), deleteError: $('cmDeleteError'),
        commentCount: $('cmCommentCount'), commentList: $('cmCommentList'), commentForm: $('cmCommentForm'),
        commentAuthor: $('cmCommentAuthor'), commentContent: $('cmCommentContent'), commentError: $('cmCommentError')
    };

    let posts = [];              // 목록용 요약 (사진·댓글 본문 없이)
    let openPostId = null;       // 지금 보고 있는 글
    let detailPost = null;       // 지금 보고 있는 글 전체 (서버에서 따로 받아 옴)
    let pendingPhotos = [];      // 글쓰기 창에서 고른 사진 (data URL)
    const view = { category: CAT_PARAM[new URLSearchParams(location.search).get('cat')] || '전체', query: '', sort: 'new', page: 1 };

    // ---------- 브라우저 저장소 (사생활 보호 모드 등에서 막혀도 페이지는 동작) ----------
    const readJSON = (store, key, fallback) => {
        try { return JSON.parse(store.getItem(key)) ?? fallback; } catch (e) { return fallback; }
    };
    const writeJSON = (store, key, value) => {
        try { store.setItem(key, JSON.stringify(value)); return true; } catch (e) { return false; }
    };

    // ---------- 서버 ----------
    async function api(method, body, query = '') {
        const res = await fetch(API_URL + query, method === 'GET'
            ? { cache: 'no-store' }
            : { method, headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) });
        const data = await res.json().catch(() => ({}));
        if (!res.ok) throw new Error(data.error || `게시판 서버에 연결하지 못했어요. (${res.status})`);
        return data;
    }

    // 로그인했으면 Supabase 로그인 토큰 (서버가 회원·관리자인지 확인할 때 씀)
    async function accessToken() {
        if (!isLoggedIn() || typeof getSupabase !== 'function' || !SUPABASE_URL) return null;
        try { return (await (await getSupabase()).auth.getSession()).data.session?.access_token || null; } catch (e) { return null; }
    }
    // 관리자면 삭제할 때 비밀번호를 묻지 않음 (진짜 확인은 DB 가 함)
    let isAdmin = false;
    (async () => {
        if (!(await accessToken())) return;
        const { data } = await (await getSupabase()).rpc('board_is_admin');
        isAdmin = data === true;
        if (isAdmin) {
            els.deletePassword.placeholder = '관리자: 비밀번호 없이 삭제';
            els.deletePassword.required = false;
        }
    })().catch(() => {});

    const summarize = ({ images, comments, ...rest }) => ({ ...rest, imageCount: (images || []).length, commentCount: (comments || []).length });

    async function refreshList() {
        try {
            posts = (await api('GET')).posts || [];
            renderStatus('');
        } catch (e) {
            renderStatus(`⚠️ 글 목록을 불러오지 못했어요. ${e.message}`);
        }
        render();
    }

    // 서버가 돌려준 글 하나로 보고 있는 글과 목록 요약을 함께 바꿈
    function applyPost(post) {
        if (post.id === openPostId) detailPost = post;
        const i = posts.findIndex(p => p.id === post.id);
        if (i >= 0) posts[i] = summarize(post); else posts.push(summarize(post));
        render();
    }

    // ---------- 도우미 ----------
    function formatDate(ts) {
        const diff = Date.now() - ts;
        if (diff < 60 * 1000) return '방금 전';
        if (diff < 60 * 60 * 1000) return `${Math.floor(diff / 60000)}분 전`;
        if (diff < DAY) return `${Math.floor(diff / 3600000)}시간 전`;
        const d = new Date(ts);
        return `${d.getFullYear()}.${String(d.getMonth() + 1).padStart(2, '0')}.${String(d.getDate()).padStart(2, '0')}`;
    }

    // 태그를 직접 만들고 글자는 textContent로만 넣는다(사용자가 쓴 글에 HTML이 있어도 실행되지 않음)
    function el(tag, className, text) {
        const node = document.createElement(tag);
        if (className) node.className = className;
        if (text !== undefined) node.textContent = text;
        return node;
    }

    function renderStatus(message) {
        els.status.textContent = message;
        els.status.hidden = !message;
    }

    // ---------- 목록 ----------
    function filteredPosts() {
        const q = view.query.toLowerCase();
        const list = posts.filter(p =>
            (view.category === '전체' || p.category === view.category) &&
            (!q || [p.title, p.content, p.author].some(t => String(t).toLowerCase().includes(q))));
        const key = {
            new: p => p.createdAt,
            views: p => p.views || 0,
            likes: reactionTotal,
            comments: p => p.commentCount || 0
        }[view.sort];
        // 공지사항은 '전체'에서도 맨 위에 고정
        const pin = p => (view.category === '전체' && p.category === '공지사항') ? 1 : 0;
        return list.sort((a, b) => (pin(b) - pin(a)) || (key(b) - key(a)) || (b.createdAt - a.createdAt));
    }

    function render() {
        const list = filteredPosts();
        const pages = Math.max(1, Math.ceil(list.length / PAGE_SIZE));
        view.page = Math.min(view.page, pages);
        const start = (view.page - 1) * PAGE_SIZE;

        els.list.replaceChildren(...list.slice(start, start + PAGE_SIZE).map((p, i) => {
            const li = el('li', 'cm-item' + (p.category === '공지사항' ? ' cm-pinned' : ''));
            const btn = el('button', 'cm-item-btn');
            btn.type = 'button';
            btn.dataset.id = p.id;

            const num = el('span', 'cm-num', p.category === '공지사항' ? '📌' : String(list.length - start - i));
            const main = el('span', 'cm-item-main');
            const titleRow = el('span', 'cm-item-title');
            titleRow.append(el('span', `cm-badge cm-cat-${p.category}`, p.category), el('span', 'cm-title-text', p.title));
            const commentN = p.commentCount || 0;
            if (commentN) titleRow.append(el('span', 'cm-comment-n', `[${commentN}]`));
            if (Date.now() - p.createdAt < DAY) titleRow.append(el('span', 'cm-new', 'N'));
            if (p.category === '중고장터' && p.price) titleRow.append(el('span', 'cm-price', p.price));

            const meta = el('span', 'cm-item-meta');
            meta.append(el('span', '', p.author), el('span', '', formatDate(p.createdAt)),
                el('span', '', `👁 ${p.views || 0}`), el('span', '', `💬 ${commentN}`), el('span', '', `😀 ${reactionTotal(p)}`));
            main.append(titleRow, meta);
            btn.append(num, main);
            const thumb = isPhoto(p.thumb) ? p.thumb : null;
            if (thumb) {
                const img = el('img', 'cm-thumb');
                img.src = thumb;
                img.alt = '';
                btn.append(img);
            }
            li.append(btn);
            return li;
        }));
        els.empty.hidden = list.length > 0;

        // 페이지 번호
        els.pagination.replaceChildren();
        if (pages > 1) {
            for (let n = 1; n <= pages; n++) {
                const b = el('button', 'cm-page' + (n === view.page ? ' active' : ''), String(n));
                b.type = 'button';
                b.dataset.page = n;
                if (n === view.page) b.setAttribute('aria-current', 'page');
                els.pagination.append(b);
            }
        }

        // 열려 있는 글도 새 내용으로
        if (detailPost) renderDetail();
    }

    // ---------- 글 보기 ----------
    const myReactions = () => readJSON(localStorage, REACTED_KEY, {});

    function renderDetail() {
        const p = detailPost;
        if (!p) return;
        els.detailCategory.textContent = p.category;
        els.detailCategory.className = `cm-badge cm-cat-${p.category}`;
        els.detailTitle.textContent = p.title;
        els.detailMeta.textContent = `${p.author} · ${formatDate(p.createdAt)} · 조회 ${p.views || 0}`;
        els.detailContent.textContent = p.content;
        els.detailPrice.hidden = !(p.category === '중고장터' && p.price);
        els.detailPrice.textContent = `💰 ${p.price || ''}`;
        const photos = (p.images || []).filter(isPhoto);
        els.detailImages.hidden = !photos.length;
        els.detailImages.replaceChildren(...photos.map((src, i) => {
            const img = el('img');
            img.src = src;
            img.alt = `${p.title} 사진 ${i + 1}`;
            img.loading = 'lazy';
            return img;
        }));

        // 반응 버튼: 이모지마다 개수, 내가 누른 것은 강조
        const mine = myReactions()[p.id] || [];
        els.reactions.replaceChildren(...REACTIONS.map(emoji => {
            const b = el('button', 'cm-reaction' + (mine.includes(emoji) ? ' active' : ''), `${emoji} ${(p.reactions || {})[emoji] || 0}`);
            b.type = 'button';
            b.dataset.emoji = emoji;
            b.setAttribute('aria-pressed', String(mine.includes(emoji)));
            b.setAttribute('aria-label', `${emoji} 반응`);
            return b;
        }));

        const comments = p.comments || [];
        els.commentCount.textContent = comments.length;
        els.commentList.replaceChildren(...comments.map(c => {
            const li = el('li', 'cm-comment');
            const head = el('div', 'cm-comment-head');
            head.append(el('strong', '', c.author), el('span', '', formatDate(c.createdAt)));
            li.append(head, el('p', '', c.content));
            return li;
        }));
        if (!comments.length) els.commentList.append(el('li', 'cm-comment-empty', '아직 댓글이 없어요.'));
    }

    // 목록 ↔ 글 보기 전환. 주소에 #post-글id 를 남겨 브라우저 뒤로가기로 목록에 돌아올 수 있게 함
    function showList() {
        openPostId = detailPost = null;
        els.detail.hidden = true;
        els.listView.hidden = false;
    }

    function backToList() {
        if (history.state?.post) { history.back(); return; }   // 목록에서 들어왔으면 뒤로가기와 같게
        showList();
        history.replaceState(null, '', location.pathname + location.search);
    }

    window.addEventListener('popstate', () => {
        const m = location.hash.match(/^#post-(.+)$/);
        if (m) openDetail(decodeURIComponent(m[1]), false);
        else showList();
    });

    // 글을 서버에서 받아 오는 동안 보여 줄 빈 화면
    function renderDetailMessage(title) {
        els.detailCategory.textContent = '';
        els.detailCategory.className = 'cm-badge';
        els.detailTitle.textContent = title;
        els.detailMeta.textContent = els.detailContent.textContent = '';
        els.detailPrice.hidden = els.detailImages.hidden = true;
        els.reactions.replaceChildren();
        els.commentList.replaceChildren();
        els.commentCount.textContent = '0';
    }

    async function openDetail(id, push = true) {
        openPostId = id;
        detailPost = null;
        els.deleteForm.hidden = true;
        els.deleteError.textContent = els.commentError.textContent = '';
        els.deletePassword.value = '';
        els.commentAuthor.value ||= readJSON(localStorage, NICK_KEY, '') || localStorage.getItem('f1_current_user') || '';
        renderDetailMessage('불러오는 중…');
        els.listView.hidden = true;
        els.detail.hidden = false;
        if (push && location.hash !== `#post-${id}`) history.pushState({ post: id }, '', `#post-${id}`);
        els.board.scrollIntoView({ behavior: 'smooth', block: 'start' });

        // 조회수: 같은 창에서는 한 번만 센다 (처음 열 때는 view 요청이 글을 같이 돌려줌)
        const viewed = readJSON(sessionStorage, VIEWED_KEY, []);
        const first = !viewed.includes(id);
        try {
            const { post } = first
                ? await api('POST', { action: 'view', id })
                : await api('GET', null, `?id=${encodeURIComponent(id)}`);
            if (first) writeJSON(sessionStorage, VIEWED_KEY, [...viewed, id]);
            if (openPostId !== id) return;   // 그사이 다른 글로 옮겼으면 버림
            applyPost(post);
        } catch (e) {
            if (openPostId === id) renderDetailMessage(e.message);
        }
    }

    function closeDialog(dialog) {
        if (dialog.open) dialog.close();
    }

    els.back.addEventListener('click', backToList);

    // ---------- 글쓰기 ----------
    els.writeBtn.addEventListener('click', () => {
        els.writeForm.reset();
        els.writeError.textContent = '';
        els.contentCount.textContent = '0 / 2000';
        els.author.value = readJSON(localStorage, NICK_KEY, '') || localStorage.getItem('f1_current_user') || '';
        // 공지사항은 로그인한 사람만 쓸 수 있음 (사이트의 로그인 방식을 그대로 따름)
        const noticeOption = els.category.querySelector('option[value="공지사항"]');
        noticeOption.disabled = !isLoggedIn();
        els.category.value = (view.category !== '전체' && !(view.category === '공지사항' && !isLoggedIn())) ? view.category : '커뮤니티';
        els.priceRow.hidden = els.photoRow.hidden = els.category.value !== '중고장터';
        pendingPhotos = [];
        els.photoPreview.replaceChildren();
        els.writeDialog.showModal();
        (els.author.value ? els.title : els.author).focus();
    });

    els.category.addEventListener('change', () => {
        els.priceRow.hidden = els.photoRow.hidden = els.category.value !== '중고장터';
    });

    // 사진을 줄여 JPEG data URL로 만든다 (원본 그대로 넣으면 저장 공간이 금방 찬다)
    async function shrinkPhoto(file, size = PHOTO_SIZE, quality = 0.75) {
        const url = typeof file === 'string' ? file : URL.createObjectURL(file);
        try {
            const img = new Image();
            img.src = url;
            await img.decode();
            const scale = Math.min(1, size / Math.max(img.naturalWidth, img.naturalHeight));
            const canvas = document.createElement('canvas');
            canvas.width = Math.round(img.naturalWidth * scale);
            canvas.height = Math.round(img.naturalHeight * scale);
            canvas.getContext('2d').drawImage(img, 0, 0, canvas.width, canvas.height);
            return canvas.toDataURL('image/jpeg', quality);
        } finally {
            if (url !== file) URL.revokeObjectURL(url);
        }
    }

    els.photos.addEventListener('change', async () => {
        const files = [...els.photos.files].filter(f => f.type.startsWith('image/'));
        els.writeError.textContent = files.length > MAX_PHOTOS ? `사진은 ${MAX_PHOTOS}장까지만 올라가요. 앞의 ${MAX_PHOTOS}장만 넣었어요.` : '';
        try {
            pendingPhotos = await Promise.all(files.slice(0, MAX_PHOTOS).map(f => shrinkPhoto(f)));
        } catch (e) {
            pendingPhotos = [];
            els.writeError.textContent = '사진을 읽지 못했어요. 다른 사진으로 골라 주세요.';
        }
        els.photoPreview.replaceChildren(...pendingPhotos.map((src, i) => {
            const img = el('img');
            img.src = src;
            img.alt = `첨부 사진 ${i + 1}`;
            return img;
        }));
    });

    els.content.addEventListener('input', () => {
        els.contentCount.textContent = `${els.content.value.length} / 2000`;
    });

    els.writeForm.addEventListener('submit', async (e) => {
        e.preventDefault();
        const author = els.author.value.trim();
        const password = els.password.value;
        const title = els.title.value.trim();
        const content = els.content.value.trim();
        const problem =
            !author ? ['닉네임을 입력해 주세요.', els.author] :
            password.length < 4 ? ['비밀번호는 4자 이상이어야 해요.', els.password] :
            !title ? ['제목을 입력해 주세요.', els.title] :
            !content ? ['내용을 입력해 주세요.', els.content] :
            (els.category.value === '공지사항' && !isLoggedIn()) ? ['공지사항은 로그인 후 쓸 수 있어요.', els.category] :
            (els.category.value === '중고장터' && !els.price.value.trim()) ? ['판매 가격을 입력해 주세요. (예: 30,000원 / 나눔)', els.price] : null;
        if (problem) {
            els.writeError.textContent = problem[0];
            problem[1].focus();
            return;
        }

        const market = els.category.value === '중고장터';
        const submit = els.writeForm.querySelector('[type="submit"]');
        submit.disabled = true;
        let post;
        try {
            const images = market ? pendingPhotos : [];
            // 공지사항은 서버가 로그인 토큰으로 회원인지 확인함
            ({ post } = await api('POST', { action: 'create', accessToken: await accessToken(), post: {
                author, password, title, content,
                category: els.category.value,
                price: market ? els.price.value.trim() : '',
                images, thumb: images.length ? await shrinkPhoto(images[0], THUMB_SIZE, 0.7) : ''
            } }));
        } catch (err) {
            els.writeError.textContent = err.message;
            return;
        } finally {
            submit.disabled = false;
        }
        writeJSON(localStorage, NICK_KEY, author);
        closeDialog(els.writeDialog);
        // 새 글이 보이도록 처음 화면으로
        Object.assign(view, { category: '전체', query: '', sort: 'new', page: 1 });
        els.search.value = '';
        els.sort.value = 'new';
        setActiveTab('전체');
        applyPost(post);
        openDetail(post.id);
    });

    // ---------- 반응 / 삭제 / 댓글 ----------
    els.reactions.addEventListener('click', async (e) => {
        const btn = e.target.closest('.cm-reaction');
        const id = openPostId;
        if (!btn || !id) return;
        const emoji = btn.dataset.emoji;
        const all = myReactions();
        const mine = new Set(all[id] || []);
        const had = mine.has(emoji);
        try {
            const { post } = await api('POST', { action: 'react', id, emoji, delta: had ? -1 : 1 });
            had ? mine.delete(emoji) : mine.add(emoji);
            all[id] = [...mine];
            writeJSON(localStorage, REACTED_KEY, all);
            applyPost(post);
        } catch (err) {
            els.commentError.textContent = err.message;
        }
    });

    els.deleteToggle.addEventListener('click', () => {
        els.deleteForm.hidden = !els.deleteForm.hidden;
        els.deleteError.textContent = '';
        if (!els.deleteForm.hidden) els.deletePassword.focus();
    });

    els.deleteForm.addEventListener('submit', async (e) => {
        e.preventDefault();
        const id = openPostId;
        if (!id) return;
        try {
            await api('POST', { action: 'delete', id, password: els.deletePassword.value, accessToken: await accessToken() });
        } catch (err) {
            els.deleteError.textContent = err.message;
            els.deletePassword.select();
            return;
        }
        posts = posts.filter(p => p.id !== id);
        backToList();
        render();
    });

    els.commentForm.addEventListener('submit', async (e) => {
        e.preventDefault();
        const id = openPostId;
        const author = els.commentAuthor.value.trim();
        const content = els.commentContent.value.trim();
        if (!author || !content) {
            els.commentError.textContent = !author ? '닉네임을 입력해 주세요.' : '댓글 내용을 입력해 주세요.';
            (!author ? els.commentAuthor : els.commentContent).focus();
            return;
        }
        els.commentError.textContent = '';
        writeJSON(localStorage, NICK_KEY, author);
        try {
            applyPost((await api('POST', { action: 'comment', id, author, content })).post);
        } catch (err) {
            els.commentError.textContent = err.message;
            return;
        }
        els.commentContent.value = '';
        els.commentContent.focus();
    });

    // ---------- 목록 조작 ----------
    function setActiveTab(category) {
        els.tabs.querySelectorAll('.cm-tab').forEach(t => {
            const on = t.dataset.category === category;
            t.classList.toggle('active', on);
            t.setAttribute('aria-selected', String(on));
        });
    }

    els.tabs.addEventListener('click', (e) => {
        const tab = e.target.closest('.cm-tab');
        if (!tab) return;
        view.category = tab.dataset.category;
        view.page = 1;
        setActiveTab(view.category);
        render();
    });

    els.search.addEventListener('input', () => {
        view.query = els.search.value.trim();
        view.page = 1;
        render();
    });

    els.sort.addEventListener('change', () => {
        view.sort = els.sort.value;
        view.page = 1;
        render();
    });

    els.list.addEventListener('click', (e) => {
        const btn = e.target.closest('.cm-item-btn');
        if (btn) openDetail(btn.dataset.id);
    });

    els.pagination.addEventListener('click', (e) => {
        const b = e.target.closest('.cm-page');
        if (!b) return;
        view.page = Number(b.dataset.page);
        render();
        els.list.scrollIntoView({ behavior: 'smooth', block: 'start' });
    });

    // 창 닫기: ✕/취소 버튼, 바깥(어두운 곳) 클릭
    document.querySelectorAll('.cm-dialog').forEach(dialog => {
        dialog.addEventListener('click', (e) => {
            if (e.target.closest('[data-close]') || e.target === dialog) closeDialog(dialog);
        });
    });

    // ---------- 시작 ----------
    (async () => {
        setActiveTab(view.category);
        await refreshList();
        const m = location.hash.match(/^#post-(.+)$/);
        if (m) openDetail(decodeURIComponent(m[1]), false);
    })();
})();
