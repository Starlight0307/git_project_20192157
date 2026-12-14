// =============================================================
// tour.js : 관광정보 (tour.html) — 한국관광공사 국문 관광정보 서비스(KorService2)
// 키: 내 컴퓨터에서는 버스 앱의 config.js(BUS_API_KEY), Vercel에서는 서버(/api/proxy)가 키를 붙임
//     → 공공데이터포털에서 "한국관광공사_국문 관광정보 서비스_GW" 활용신청이 되어 있어야 함
// =============================================================
(() => {
    const TOUR_API = 'https://apis.data.go.kr/B551011/KorService2';
    const PAGE_SIZE = 12;
    const TYPES = { 12: '관광지', 14: '문화시설', 15: '축제·행사', 25: '여행코스', 28: '레포츠', 32: '숙박', 38: '쇼핑', 39: '음식점' };
    const TYPE_ICONS = { '': 'fa-border-all', 12: 'fa-camera', 14: 'fa-building-columns', 15: 'fa-champagne-glasses', 25: 'fa-route', 28: 'fa-person-hiking', 32: 'fa-bed', 38: 'fa-bag-shopping', 39: 'fa-utensils' };
    const AREAS = { 1: '서울', 2: '인천', 3: '대전', 4: '대구', 5: '광주', 6: '부산', 7: '울산', 8: '세종', 31: '경기', 32: '강원', 33: '충북', 34: '충남', 35: '경북', 36: '경남', 37: '전북', 38: '전남', 39: '제주' };
    const NO_IMAGE = 'https://images.unsplash.com/photo-1538485399081-7191377e8241?q=60&w=600&auto=format&fit=crop';

    const $ = (id) => document.getElementById(id);
    const els = {
        form: $('tourForm'), areas: $('tourAreas'), types: $('tourTypes'), keyword: $('tourKeyword'),
        nearby: $('tourNearby'), status: $('tourStatus'), grid: $('tourGrid'), more: $('tourMore'),
        modal: $('tourModal'), modalTitle: $('tourModalTitle'), modalBody: $('tourModalBody'),
        modalType: $('tourModalType'), cover: $('tourCover')
    };
    const filter = { area: '', type: '12' };   // 고른 지역·종류 ('' = 전국/전체)
    // 지금 보고 있는 검색 조건 (더 보기에서 다음 쪽을 부를 때 그대로 씀)
    let query = null;
    let page = 1;
    let items = [];
    let modalMap = null;
    let resultMap = null;
    const pins = [];             // items 와 같은 순서의 지도 핀

    // ---------- API ----------
    const toArray = (v) => v == null || v === '' ? [] : Array.isArray(v) ? v : [v];

    async function fetchTour(operation, params) {
        const common = { MobileOS: 'ETC', MobileApp: 'Telemetry', _type: 'json', ...params };
        // 키는 이미 인코딩된 값이라 그대로 붙이고, 나머지 조건만 인코딩
        const url = typeof BUS_API_KEY !== 'undefined' && BUS_API_KEY
            ? `${TOUR_API}/${operation}?serviceKey=${BUS_API_KEY}&${new URLSearchParams(common)}`
            : `/api/proxy?${new URLSearchParams({ to: 'tour', path: `/${operation}`, ...common })}`;
        const res = await fetch(url, { signal: AbortSignal.timeout(10000) });
        const text = await res.text();
        if (text.includes('SERVICE_KEY')) throw new Error('이 키는 관광정보 서비스 활용신청이 안 되어 있어요. 공공데이터포털에서 "한국관광공사_국문 관광정보 서비스_GW"를 신청해 주세요.');
        if (!res.ok) throw new Error(`응답 오류 ${res.status}`);
        let data;
        try { data = JSON.parse(text); } catch { throw new Error('응답 형식을 읽을 수 없어요.'); }
        const header = data.response?.header;
        if (header?.resultCode !== '0000') throw new Error(header?.resultMsg || '알 수 없는 응답이에요.');
        const body = data.response.body;
        return { list: toArray(body.items?.item), total: Number(body.totalCount) || 0 };
    }

    // ---------- 목록 ----------
    function cardHtml(item, index) {
        const type = TYPES[item.contenttypeid] || '관광';
        const distance = item.dist ? `<span class="tour-dist">${(Number(item.dist) / 1000).toFixed(1)}km</span>` : '';
        return `
            <button type="button" class="tour-card" data-index="${index}" style="animation-delay:${(index % PAGE_SIZE) * 40}ms">
                <img src="${escapeHtml(item.firstimage || NO_IMAGE)}" alt="" loading="lazy">
                <span class="tour-tag"><i class="fa-solid ${TYPE_ICONS[item.contenttypeid] || 'fa-location-dot'}"></i>${type}</span>
                ${distance}
                <span class="tour-text">
                    <strong>${escapeHtml(item.title)}</strong>
                    <small>${escapeHtml(item.addr1 || '주소 정보 없음')}</small>
                </span>
            </button>`;
    }

    // ---------- 결과 지도 (카카오맵) ----------
    const hasKakao = () => typeof kakao !== 'undefined' && !!kakao.maps?.Map;

    // ---------- 내 위치 · 길찾기 ----------
    let myPos = null;        // { lat, lng } 한 번 받으면 기억
    let meDot = null;        // 결과 지도 위 파란 점
    function locateMe() {
        return new Promise((resolve, reject) => {
            if (!navigator.geolocation) return reject(new Error('이 브라우저는 위치 기능을 지원하지 않아요.'));
            navigator.geolocation.getCurrentPosition(pos => {
                myPos = { lat: pos.coords.latitude, lng: pos.coords.longitude };
                drawMe();
                resolve(myPos);
            }, err => reject(new Error(err.code === 1 ? '위치 권한이 꺼져 있어요. 주소창에서 위치 권한을 허용해 주세요.' : '현재 위치를 알 수 없어요.')),
            { enableHighAccuracy: true, timeout: 10000, maximumAge: 60000 });
        });
    }
    function drawMe() {
        if (!resultMap || !myPos) return;
        meDot?.setMap(null);
        meDot = new kakao.maps.CustomOverlay({ position: new kakao.maps.LatLng(myPos.lat, myPos.lng), content: '<div class="tour-me" title="내 위치"></div>', zIndex: 5 });
        meDot.setMap(resultMap);
    }
    // 카카오맵 길찾기 주소 (이름의 , / 는 주소 구분자라 공백으로)
    const placeName = (name) => encodeURIComponent(String(name).replace(/[,/]/g, ' '));
    const routeUrl = (name, lat, lng, from) => from
        ? `https://map.kakao.com/link/from/${placeName('내 위치')},${from.lat},${from.lng}/to/${placeName(name)},${lat},${lng}`
        : `https://map.kakao.com/link/to/${placeName(name)},${lat},${lng}`;
    // 새 탭은 클릭 순간에 열어야 팝업 차단에 안 걸림 → 먼저 열고 위치를 받은 뒤 주소를 넣음
    async function openRoute(name, lat, lng) {
        const win = window.open('', '_blank');
        let from = myPos;
        if (!from) { try { from = await locateMe(); } catch (e) { /* 위치를 못 받으면 도착지만 넣어 열고, 출발지는 카카오맵에서 고름 */ } }
        const url = routeUrl(name, lat, lng, from);
        if (win) { win.opener = null; win.location.href = url; } else location.href = url;
    }
    function initResultMap() {
        if (!hasKakao()) return;
        resultMap = new kakao.maps.Map($('tourResultMap'), { center: new kakao.maps.LatLng(36.4, 127.8), level: 13 });
        resultMap.addControl(new kakao.maps.ZoomControl(), kakao.maps.ControlPosition.RIGHT);
        // 지도 왼쪽 위 "내 위치" 버튼: 내 위치를 파란 점으로 보여 주고 그쪽으로 이동
        const button = document.createElement('button');
        button.type = 'button';
        button.className = 'tour-locate';
        button.innerHTML = '<i class="fa-solid fa-location-crosshairs"></i> 내 위치';
        button.addEventListener('click', async () => {
            button.disabled = true;
            try {
                const { lat, lng } = await locateMe();
                resultMap.setCenter(new kakao.maps.LatLng(lat, lng));
                if (resultMap.getLevel() > 8) resultMap.setLevel(8);
            } catch (error) {
                els.status.textContent = error.message;
            } finally {
                button.disabled = false;
            }
        });
        $('tourResultMap').parentElement.appendChild(button);
    }

    function addPins(list, start) {
        if (!resultMap) return;
        list.forEach((item, i) => {
            const x = Number(item.mapx), y = Number(item.mapy);
            if (!x || !y) { pins.push(null); return; }
            const index = start + i;
            // 번호 핀 (HTML) — 누르면 상세, 올리면 카드와 같이 강조
            const el = document.createElement('div');
            el.className = 'tour-pin';
            el.title = item.title;
            el.innerHTML = `<span>${index + 1}</span>`;
            el.addEventListener('click', () => openDetail(items[index]));
            el.addEventListener('mouseenter', () => highlight(index, true));
            el.addEventListener('mouseleave', () => highlight(index, false));
            const pin = new kakao.maps.CustomOverlay({ position: new kakao.maps.LatLng(y, x), content: el, yAnchor: 1, clickable: true });
            pin.setMap(resultMap);
            pins.push(pin);
        });
        const points = pins.filter(Boolean);
        if (!points.length) return;
        const bounds = new kakao.maps.LatLngBounds();
        points.forEach(pin => bounds.extend(pin.getPosition()));
        resultMap.setBounds(bounds, 30, 30, 30, 30);
        if (resultMap.getLevel() < 5) resultMap.setLevel(5);   // 핀이 하나뿐이어도 너무 가까이 가지 않게
    }

    // 카드 ↔ 지도 핀 같이 강조
    function highlight(index, on) {
        els.grid.querySelector(`.tour-card[data-index="${index}"]`)?.classList.toggle('is-hot', on);
        const pin = pins[index];
        pin?.getContent().classList.toggle('is-hot', on);
        pin?.setZIndex(on ? 10 : 0);
    }

    async function load(reset) {
        if (reset) { page = 1; items = []; els.grid.innerHTML = ''; pins.forEach(pin => pin?.setMap(null)); pins.length = 0; }
        els.more.hidden = true;
        els.status.innerHTML = '<span class="spinner-border spinner-border-sm text-danger me-2"></span>불러오는 중…';
        try {
            const { list, total } = await fetchTour(query.operation, { ...query.params, numOfRows: PAGE_SIZE, pageNo: page });
            const start = items.length;
            items.push(...list);
            els.grid.insertAdjacentHTML('beforeend', list.map((item, i) => cardHtml(item, start + i)).join(''));
            addPins(list, start);
            els.status.innerHTML = total
                ? `${escapeHtml(query.label)}에서 <strong>${total.toLocaleString()}곳</strong>을 찾았어요.`
                : `${escapeHtml(query.label)}에서 찾은 곳이 없어요. 다른 지역이나 종류를 골라 보세요.`;
            els.more.hidden = items.length >= total;
        } catch (error) {
            console.warn('관광정보 불러오기 실패:', error);
            els.status.innerHTML = `<i class="fa-solid fa-triangle-exclamation text-warning me-1"></i>${escapeHtml(error.message)}`;
        }
    }

    function search(event) {
        event?.preventDefault();
        const keyword = els.keyword.value.trim();
        const params = { arrange: 'Q' };   // Q: 대표 이미지가 있는 것 먼저, 최근 수정순
        if (filter.area) params.areaCode = filter.area;
        if (filter.type) params.contentTypeId = filter.type;
        const label = [AREAS[filter.area] || '전국', TYPES[filter.type] || '전체', keyword && `'${keyword}'`].filter(Boolean).join(' ');
        query = keyword
            ? { operation: 'searchKeyword2', params: { ...params, keyword }, label }
            : { operation: 'areaBasedList2', params, label };
        load(true);
    }

    function searchNearby() {
        if (!navigator.geolocation) { els.status.textContent = '이 브라우저는 위치 기능을 지원하지 않아요.'; return; }
        els.status.innerHTML = '<span class="spinner-border spinner-border-sm text-danger me-2"></span>현재 위치를 찾는 중…';
        navigator.geolocation.getCurrentPosition(pos => {
            myPos = { lat: pos.coords.latitude, lng: pos.coords.longitude };
            drawMe();
            const params = { mapX: pos.coords.longitude, mapY: pos.coords.latitude, radius: 5000, arrange: 'S' };   // S: 가까운 순(이미지 있는 것)
            if (filter.type) params.contentTypeId = filter.type;
            query = { operation: 'locationBasedList2', params, label: `내 주변 5km ${TYPES[filter.type] || '전체'}` };
            load(true);
        }, err => {
            els.status.textContent = err.code === 1 ? '위치 권한이 꺼져 있어요. 주소창에서 위치 권한을 허용해 주세요.' : '현재 위치를 알 수 없어요.';
        }, { enableHighAccuracy: true, timeout: 10000, maximumAge: 60000 });
    }

    // ---------- 상세 보기 ----------
    // 홈페이지 값은 <a href="..."> HTML로 오기 때문에 주소만 꺼내 씀 (그대로 넣으면 스크립트가 섞일 수 있음)
    const homepageUrl = (html) => (String(html || '').match(/https?:\/\/[^"'\s<>]+/) || [])[0];

    async function openDetail(item) {
        els.modalTitle.textContent = item.title;
        els.modalType.innerHTML = `<i class="fa-solid ${TYPE_ICONS[item.contenttypeid] || 'fa-location-dot'}"></i>${TYPES[item.contenttypeid] || '관광'}`;
        els.cover.style.backgroundImage = `url("${encodeURI(item.firstimage || NO_IMAGE)}")`;
        els.modalBody.innerHTML = '<div class="text-center py-5"><span class="spinner-border text-danger"></span></div>';
        bootstrap.Modal.getOrCreateInstance(els.modal).show();
        let detail = item;
        try {
            const { list } = await fetchTour('detailCommon2', { contentId: item.contentid });
            detail = { ...item, ...(list[0] || {}) };
        } catch (error) {
            console.warn('상세정보 실패:', error);
        }
        const url = homepageUrl(detail.homepage);
        // 설명은 <br> 이 섞여 오므로 줄바꿈으로 바꾼 뒤 태그를 모두 지우고 글자만 넣음
        const overview = String(detail.overview || '소개 글이 없어요.').replace(/<br\s*\/?>/gi, '\n').replace(/<[^>]*>/g, '');
        els.modalBody.innerHTML = `
            <div class="tour-body">
                <p class="tour-overview">${escapeHtml(overview)}</p>
                <aside>
                    <ul class="tour-facts">
                        <li><i class="fa-solid fa-location-dot"></i><span>${escapeHtml([detail.addr1, detail.addr2].filter(Boolean).join(' ') || '주소 정보 없음')}</span></li>
                        ${detail.tel ? `<li><i class="fa-solid fa-phone"></i><span>${escapeHtml(detail.tel.replace(/<[^>]*>/g, ''))}</span></li>` : ''}
                        ${url ? `<li><i class="fa-solid fa-globe"></i><a href="${escapeHtml(url)}" target="_blank" rel="noopener" class="link-light">${escapeHtml(url)}</a></li>` : ''}
                    </ul>
                    <button type="button" class="btn btn-danger btn-sm w-100 fw-bold mb-2" id="tourRouteBtn" hidden><i class="fa-solid fa-route me-1"></i>내 위치에서 길찾기 (카카오맵)</button>
                    <div class="tour-map" id="tourMap"></div>
                </aside>
            </div>`;
        const x = Number(detail.mapx), y = Number(detail.mapy);
        if (x && y) {
            $('tourRouteBtn').hidden = false;
            $('tourRouteBtn').addEventListener('click', () => openRoute(item.title, y, x));
        }
        if (!x || !y || !hasKakao()) { $('tourMap').hidden = true; return; }
        const position = new kakao.maps.LatLng(y, x);
        modalMap = new kakao.maps.Map($('tourMap'), { center: position, level: 4 });
        modalMap.setZoomable(false);   // 휠 확대는 상세 창 스크롤과 겹쳐서 끔
        new kakao.maps.CustomOverlay({ position, content: `<div class="tour-pin is-hot"><span>★</span></div>`, yAnchor: 1 }).setMap(modalMap);
        new kakao.maps.CustomOverlay({ position, content: `<div class="tour-map-label">${escapeHtml(item.title)}</div>`, yAnchor: 2.6 }).setMap(modalMap);
        if (myPos) new kakao.maps.CustomOverlay({ position: new kakao.maps.LatLng(myPos.lat, myPos.lng), content: '<div class="tour-me" title="내 위치"></div>' }).setMap(modalMap);
        // 모달이 다 열린 뒤 크기를 다시 계산해야 지도가 꽉 참
        setTimeout(() => { modalMap.relayout(); modalMap.setCenter(position); }, 300);
    }

    // ---------- 시작 ----------
    // 지역 탭 · 종류 칩: 누르면 바로 다시 찾음
    els.areas.innerHTML = [['', '전국'], ...Object.entries(AREAS)].map(([code, name]) =>
        `<button type="button" class="tour-area${code === filter.area ? ' active' : ''}" data-area="${code}" role="tab" aria-selected="${code === filter.area}">${name}</button>`).join('');
    els.types.innerHTML = [['', '전체'], ...Object.entries(TYPES)].map(([code, name]) =>
        `<button type="button" class="tour-type${code === filter.type ? ' active' : ''}" data-type="${code}" aria-pressed="${code === filter.type}"><i class="fa-solid ${TYPE_ICONS[code]}"></i>${name}</button>`).join('');
    const choose = (box, attr, value) => box.querySelectorAll(`[data-${attr}]`).forEach(b => {
        const on = b.dataset[attr] === value;
        b.classList.toggle('active', on);
        b.setAttribute(attr === 'area' ? 'aria-selected' : 'aria-pressed', String(on));
    });
    els.areas.addEventListener('click', (e) => {
        const b = e.target.closest('[data-area]');
        if (!b) return;
        filter.area = b.dataset.area;
        choose(els.areas, 'area', filter.area);
        search();
    });
    els.types.addEventListener('click', (e) => {
        const b = e.target.closest('[data-type]');
        if (!b) return;
        filter.type = b.dataset.type;
        choose(els.types, 'type', filter.type);
        query?.operation === 'locationBasedList2' ? searchNearby() : search();
    });
    els.form.addEventListener('submit', search);
    els.nearby.addEventListener('click', searchNearby);
    els.more.addEventListener('click', () => { page += 1; load(false); });
    els.grid.addEventListener('click', (e) => {
        const card = e.target.closest('.tour-card');
        if (card) openDetail(items[Number(card.dataset.index)]);
    });
    els.grid.addEventListener('mouseover', (e) => {
        const card = e.target.closest('.tour-card');
        if (card && !card.contains(e.relatedTarget)) highlight(Number(card.dataset.index), true);
    });
    els.grid.addEventListener('mouseout', (e) => {
        const card = e.target.closest('.tour-card');
        if (card && !card.contains(e.relatedTarget)) highlight(Number(card.dataset.index), false);
    });
    initResultMap();
    search();
})();
