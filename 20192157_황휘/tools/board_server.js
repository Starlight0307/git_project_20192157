// =============================================================
// board_server.js : 게시판 글을 함께 보기 위한 작은 서버 (설치할 패키지 없음, Node만 있으면 됨)
// 실행: 저장소 맨 위 폴더에서  node 20192157_황휘/tools/board_server.js
//       → http://localhost:3000/20192157_황휘/board.html 로 접속
// 하는 일: ① 저장소 폴더의 파일을 그대로 보여줌 (../mobile 앱도 같이 열리도록 저장소 맨 위 기준)
//          ② /api/board → Vercel과 같은 api/board.js 를 그대로 실행 (저장은 20192157_황휘/data/board.json)
// =============================================================
const http = require('http');
const fs = require('fs');
const path = require('path');

const PORT = process.env.PORT || 3000;
const ROOT = path.resolve(__dirname, '..', '..');                 // 저장소 맨 위 폴더
const boardApi = require('../../api/board.js');
const MAX_BODY = 4.5 * 1024 * 1024;                               // Vercel 함수와 같은 한도
const TYPES = { '.html': 'text/html; charset=utf-8', '.js': 'text/javascript; charset=utf-8', '.css': 'text/css; charset=utf-8', '.json': 'application/json; charset=utf-8', '.svg': 'image/svg+xml', '.png': 'image/png', '.jpg': 'image/jpeg', '.jpeg': 'image/jpeg', '.webp': 'image/webp', '.gif': 'image/gif', '.ico': 'image/x-icon', '.mp3': 'audio/mpeg', '.mp4': 'video/mp4' };

function send(res, status, body, type = 'application/json; charset=utf-8') {
    res.writeHead(status, { 'Content-Type': type });
    res.end(body);
}

// Vercel 함수가 받는 모양(req.query · req.body · res.status().json())으로 맞춰서 api/board.js 에 넘김
function handleBoard(req, res) {
    const url = new URL(req.url, 'http://x');
    res.status = (code) => { res.statusCode = code; return res; };
    res.json = (data) => send(res, res.statusCode, JSON.stringify(data));
    req.query = Object.fromEntries(url.searchParams);
    let body = '';
    req.on('data', chunk => {
        body += chunk;
        if (body.length > MAX_BODY) { send(res, 413, '{"error":"너무 커요"}'); req.destroy(); }
    });
    req.on('end', () => { req.body = body; boardApi(req, res); });
}

function handleStatic(req, res) {
    let urlPath;
    try { urlPath = decodeURIComponent(new URL(req.url, 'http://x').pathname); } catch { return send(res, 400, 'Bad Request', 'text/plain'); }
    let file = path.join(ROOT, urlPath);
    // 저장소 바깥 파일(../ 등)은 보여주지 않음
    if (file !== ROOT && !file.startsWith(ROOT + path.sep)) return send(res, 403, 'Forbidden', 'text/plain');
    if (fs.existsSync(file) && fs.statSync(file).isDirectory()) file = path.join(file, 'index.html');
    fs.readFile(file, (err, data) => err
        ? send(res, 404, 'Not Found', 'text/plain')
        : send(res, 200, data, TYPES[path.extname(file).toLowerCase()] || 'application/octet-stream'));
}

http.createServer((req, res) => {
    if (new URL(req.url, 'http://x').pathname === '/api/board') return handleBoard(req, res);
    handleStatic(req, res);
}).listen(PORT, () => {
    console.log(`게시판 서버 실행 중 → http://localhost:${PORT}/20192157_%ED%99%A9%ED%9C%98/board.html`);
});
