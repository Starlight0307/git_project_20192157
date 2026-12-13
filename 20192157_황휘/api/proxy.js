// =============================================================
// api/proxy.js : 공공 API 중계 (Vercel 서버리스 함수)
//   /api/proxy?to=gg&path=/busstationservice/v2/...&그밖의조건
// 브라우저에는 API 키가 없고, 서버가 Vercel 환경변수의 키를 붙여서 대신 요청한다.
//  - 키가 GitHub·브라우저에 드러나지 않음
//  - 서울 버스 API는 http만 지원 → https 사이트에서 브라우저가 막는 문제도 서버가 대신 받아서 해결
// 아무 주소나 중계하지 않도록 아래 5곳만 허용한다.
// 환경변수: DATA_GO_KR_KEY(공공데이터포털 키, 인코딩·디코딩 둘 다 됨), KOFIC_API_KEY, TMDB_API_KEY
// =============================================================
const TARGETS = {
    gg: { base: 'https://apis.data.go.kr/6410000', keyParam: 'serviceKey', env: 'DATA_GO_KR_KEY', encoded: true },
    seoul: { base: 'http://ws.bus.go.kr/api/rest', keyParam: 'serviceKey', env: 'DATA_GO_KR_KEY', encoded: true },
    tour: { base: 'https://apis.data.go.kr/B551011/KorService2', keyParam: 'serviceKey', env: 'DATA_GO_KR_KEY', encoded: true },
    kofic: { base: 'https://www.kobis.or.kr/kobisopenapi/webservice/rest', keyParam: 'key', env: 'KOFIC_API_KEY' },
    tmdb: { base: 'https://api.themoviedb.org/3', keyParam: 'api_key', env: 'TMDB_API_KEY' }
};

module.exports = async function handler(req, res) {
    const { to, path, ...params } = req.query || {};
    const target = Object.hasOwn(TARGETS, to) ? TARGETS[to] : null;
    // 경로는 영문·숫자·/._- 만 (../ 로 다른 곳에 가지 못하게)
    if (!target || typeof path !== 'string' || !/^\/[A-Za-z0-9_\-./]+$/.test(path) || path.includes('..')) {
        return res.status(400).json({ error: '허용되지 않은 요청이에요.' });
    }
    // 붙여 넣다 따라 들어간 따옴표·공백은 떼고, 공공데이터포털 '디코딩' 키(+ / = 그대로)를 넣었어도 되게 인코딩
    const raw = String(process.env[target.env] || '').trim().replace(/^['"]|['"]$/g, '');
    const key = target.encoded && !raw.includes('%') ? encodeURIComponent(raw) : raw;
    if (!key) return res.status(500).json({ error: `서버에 ${target.env} 키가 설정되지 않았어요.` });

    // 공공데이터포털 키는 이미 인코딩된 값이라 그대로 붙이고, 나머지 조건만 인코딩
    const query = new URLSearchParams(params).toString();
    const keyPart = `${target.keyParam}=${target.encoded ? key : encodeURIComponent(key)}`;
    const url = `${target.base}${path}?${keyPart}${query ? `&${query}` : ''}`;
    try {
        const upstream = await fetch(url, { signal: AbortSignal.timeout(9000) });
        const body = await upstream.text();
        res.setHeader('Content-Type', upstream.headers.get('content-type') || 'application/json; charset=utf-8');
        res.setHeader('Cache-Control', 'no-store');
        return res.status(upstream.status).send(body);
    } catch (error) {
        return res.status(502).json({ error: `API 서버에 연결하지 못했어요. (${error.name})` });
    }
};
