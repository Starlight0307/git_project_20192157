// =============================================================
// bus.js : 경기도 버스 도착정보 화면을 움직이는 스크립트
// 순서: ① 기본 설정 → ② API 불러오기 → ③ 자료 정리 → ④ 정류소 검색
//       → ⑤ 도착정보 → ⑥ 자동 새로고침·카운트다운 → ⑦ 즐겨찾기 → ⑧ 공통 도우미 → ⑨ 시작
// 자료 출처: 공공데이터포털 경기도_버스도착정보 조회 / 경기도_정류소 조회 / 경기도_버스노선 조회
//          + 서울특별시_정류소정보조회 / 서울특별시_버스도착정보조회 (서울 정류소는 서울 API가 서울·경기 버스를 모두 알려 줌)
// =============================================================

// ===== ① 기본 설정 =====

// 경기도 버스 API 기본 주소
const BUS_API_BASE = 'https://apis.data.go.kr/6410000';
// 키 파일(config.js)이 없으면(Vercel 배포) 서버가 키를 붙여 주는 /api/proxy 를 거침
const BUS_KEY = typeof BUS_API_KEY === 'undefined' ? '' : BUS_API_KEY;
const proxyUrl = (to, path, params) => `/api/proxy?${new URLSearchParams({ to, path, ...params })}`;

// 자동 새로고침 간격(초) — 버스 위치 자료가 보통 30초 안팎으로 바뀜
// shortcut: 개발용 키는 하루 호출 수가 제한됨, 화면을 오래 켜 둘 일이 많으면 간격을 늘리거나 운영 키로 신청할 것
const REFRESH_SECONDS = 30;

// 노선 종류 번호 → [화면에 보일 이름, 색 이름]
const ROUTE_TYPES = {
  11: ['직행좌석', 'red'], 12: ['좌석', 'blue'], 13: ['일반', 'green'], 14: ['광역급행', 'red'],
  15: ['따복', 'purple'], 16: ['순환', 'yellow'], 21: ['농어촌직행', 'red'], 22: ['농어촌좌석', 'blue'],
  23: ['농어촌', 'green'], 30: ['마을', 'yellow'], 41: ['고속', 'gray'], 42: ['시외좌석', 'gray'],
  43: ['시외일반', 'gray'], 51: ['공항리무진', 'sky'], 52: ['공항좌석', 'sky'], 53: ['공항일반', 'sky']
};

// 남은 좌석 수가 의미 있는 노선 종류 (일반·마을버스는 좌석 수를 보여주지 않음)
const SEAT_ROUTE_TYPES = [11, 12, 14, 21, 22, 41, 42, 51, 52];

// 혼잡도 번호 → 이름
const CROWD_NAMES = { 1: '여유', 2: '보통', 3: '혼잡', 4: '매우혼잡' };

// 운행 상태 → 이름 (도착 예정 버스가 없을 때 보여줌)
const FLAG_NAMES = { PASS: '도착 예정 버스 없음', STOP: '운행 종료', WAIT: '회차지에서 대기 중' };

// 브라우저 저장소 이름 (즐겨찾기·마지막으로 본 정류소)
const FAVORITES_KEY = 'gg-bus-favorites';
const LAST_STATION_KEY = 'gg-bus-last-station';

// 지금 보고 있는 정류소 { stationId, stationName, mobileNo }
let currentStation = null;
// 마지막으로 성공한 도착정보 (갱신 실패 시 이전 자료를 계속 보여주기 위함)
let lastArrivals = null;
// 가장 최근 도착정보 요청 번호 (정류소를 빠르게 바꿀 때 늦게 온 옛 응답 무시)
let latestArrivalRequest = 0;
// 다음 자동 새로고침 예약 번호
let refreshTimer = null;
// 화면에 나온 정류소 모음 (정류소 번호 → 정류소 정보, 버튼·지도 표시를 눌렀을 때 찾아 씀)
const knownStations = new Map();
// 지금 결과 목록 (지도에 작은 점으로 표시)
let listedStations = [];
// 내 위치 (주변 찾기를 했을 때만) { latitude, longitude }
let myPosition = null;
// 지도와 지도 위 표시 묶음 (처음 정류소를 열 때 만듦)
let stationMap = null;
let mapMarkers = [];
// 노선도: 지금 보고 있는 노선 { routeId, routeName, color, stops } 과 지도 위 노선 선
let currentRoute = null;
let routeLayer = [];
// 실시간 버스 위치: 지도 위 버스 표시 묶음과 자동 갱신 타이머
let liveBusLayer = null;
let liveBusTimer = null;
const LIVE_BUS_SECONDS = 15;

// 화면에서 자주 쓰는 요소들
const stationList = document.getElementById('stationList');
const resultCard = document.getElementById('resultCard');
const resultSummary = document.getElementById('resultSummary');
const busList = document.getElementById('busList');
const arrivalMeta = document.getElementById('arrivalMeta');
const refreshButton = document.getElementById('refreshButton');
const favoriteButton = document.getElementById('favoriteButton');

// ===== ② API 불러오기 =====

// 경기도 버스 API를 호출하고 응답 본문(msgBody)을 돌려주는 함수 (결과 없음이면 null)
async function fetchBusApi(path, params) {
  // 키는 이미 인코딩된 값이라 그대로 붙이고, 나머지 조건만 인코딩
  const url = BUS_KEY
    ? `${BUS_API_BASE}${path}?serviceKey=${BUS_KEY}&format=json&${new URLSearchParams(params)}`
    : proxyUrl('gg', path, { format: 'json', ...params });
  // 요청 (8초 안에 응답이 없으면 실패)
  const response = await fetch(url, { signal: AbortSignal.timeout(8000) });
  // 응답을 글자로 받음 (오류일 때 JSON이 아닌 경우가 있어서)
  const text = await response.text();
  // 키 문제는 알아보기 쉬운 말로 안내
  if (text.includes('SERVICE_KEY')) throw new Error('서비스키가 등록되지 않았거나 이 서비스의 활용신청이 안 된 키예요.');
  // 그 밖의 서버 오류
  if (!response.ok) throw new Error(`응답 오류 ${response.status}`);
  // JSON으로 변환 (형식이 깨져 있으면 실패)
  let data;
  try { data = JSON.parse(text); } catch { throw new Error('응답 형식을 읽을 수 없어요.'); }
  // 처리 결과 코드 (0: 정상, 4: 결과 없음)
  const header = data.response?.msgHeader;
  // 결과 없음은 오류가 아니라 "빈 결과"
  if (header?.resultCode === 4) return null;
  // 그 밖의 코드는 서버가 준 안내로 실패 처리
  if (header?.resultCode !== 0) throw new Error(header?.resultMessage || '알 수 없는 응답이에요.');
  // 정상 본문 반환
  return data.response.msgBody;
}

// ----- 서울 API (서울시 버스정보시스템) -----
// 서울 API는 http 주소만 지원 → https 사이트에서는 브라우저가 막으므로 /api/proxy 를 거침
const SEOUL_API_BASE = 'http://ws.bus.go.kr/api/rest';

// 서울 API를 호출하고 itemList(항상 배열)를 돌려주는 함수
async function fetchSeoulApi(path, params) {
  const url = BUS_KEY && location.protocol !== 'https:'
    ? `${SEOUL_API_BASE}${path}?serviceKey=${BUS_KEY}&resultType=json&${new URLSearchParams(params)}`
    : proxyUrl('seoul', path, { resultType: 'json', ...params });
  const response = await fetch(url, { signal: AbortSignal.timeout(8000) });
  const text = await response.text();
  // 활용신청이 안 된 키는 401 + "등록되지 않은 서비스키"
  if (response.status === 401 || text.includes('SERVICE_KEY') || text.includes('등록되지 않은')) throw new Error('서울 버스 API 활용신청이 안 된 키예요.');
  if (!response.ok) throw new Error(`응답 오류 ${response.status}`);
  let data;
  try { data = JSON.parse(text); } catch { throw new Error('응답 형식을 읽을 수 없어요.'); }
  // 0: 정상, 4: 결과 없음
  const code = String(data.msgHeader?.headerCd);
  if (code === '4') return [];
  if (code !== '0') throw new Error(data.msgHeader?.headerMsg || '알 수 없는 응답이에요.');
  return toArray(data.msgBody?.itemList);
}

// 서울 정류소 자료 → 화면용 (이름 검색은 stId/stNm/tmX/tmY, 주변 검색은 stationId/stationNm/gpsX/gpsY/dist 로 옴)
function convertSeoulStation(station) {
  return {
    stationId: String(station.stId ?? station.stationId),
    stationName: station.stNm ?? station.stationNm,
    mobileNo: String(station.arsId ?? '').trim(),
    regionName: '서울',
    x: Number(station.tmX ?? station.gpsX) || null,
    y: Number(station.tmY ?? station.gpsY) || null,
    distance: station.dist == null ? null : Number(station.dist),
    city: 'seoul'
  };
}

// 경기·서울 결과를 합치는 함수: 한쪽이 실패해도 다른 쪽 결과는 보여주고, 둘 다 실패해야 오류
// 경기 API가 주는 서울 정류소는 서울 API 쪽과 겹치므로 뺌 (서울 API가 그 정류소의 경기 버스까지 알려 줌)
async function mergeStationResults(ggPromise, seoulPromise) {
  const [gg, seoul] = await Promise.allSettled([ggPromise, seoulPromise]);
  if (gg.status === 'rejected' && seoul.status === 'rejected') throw gg.reason;
  if (seoul.status === 'rejected') console.warn('서울 정류소 조회 실패:', seoul.reason);
  if (gg.status === 'rejected') console.warn('경기 정류소 조회 실패:', gg.reason);
  const ggStations = gg.status === 'fulfilled' ? gg.value.filter(station => station.regionName !== '서울' || seoul.status === 'rejected') : [];
  // 서울 API에는 수원역 같은 경기 정류소도 일부 들어 있지만 노선이 빠져 있음 → 경기 쪽에 같은 정류소(같은 이름, 약 80m 이내)가 있으면 서울 쪽은 뺌
  const isSameStop = (a, b) => a.stationName === b.stationName && a.x && b.x && Math.hypot(a.x - b.x, a.y - b.y) < 0.0008;
  const seoulStations = seoul.status === 'fulfilled' ? seoul.value.filter(station => !ggStations.some(other => isSameStop(other, station))) : [];
  return [...ggStations, ...seoulStations];
}

// 정류소 이름으로 검색하는 함수 (경기 + 서울)
async function searchStations(keyword) {
  return mergeStationResults(
    fetchBusApi('/busstationservice/v2/getBusStationListv2', { keyword }).then(body => toArray(body?.busStationList).map(convertStation)),
    fetchSeoulApi('/stationinfo/getStationByName', { stSrch: keyword }).then(list => list.map(convertSeoulStation))
  );
}

// 좌표(경도 x, 위도 y) 주변의 정류소를 가까운 순으로 불러오는 함수 (경기 + 서울 반경 500m)
async function searchNearbyStations(longitude, latitude) {
  const stations = await mergeStationResults(
    fetchBusApi('/busstationservice/v2/getBusStationAroundListv2', { x: longitude, y: latitude }).then(body => toArray(body?.busStationAroundList).map(convertStation)),
    fetchSeoulApi('/stationinfo/getStationByPos', { tmX: longitude, tmY: latitude, radius: 500 }).then(list => list.map(convertSeoulStation))
  );
  return stations.sort((a, b) => a.distance - b.distance).slice(0, 30);
}

// 정류소 자료를 화면용 모양으로 바꾸는 함수 (정류소 번호 앞 공백 제거, 거리는 주변 조회에서만 옴)
function convertStation(station) {
  return {
    stationId: String(station.stationId),
    stationName: station.stationName,
    mobileNo: String(station.mobileNo ?? '').trim(),
    regionName: station.regionName,
    // 좌표 (x: 경도, y: 위도) — 지도 표시용
    x: Number(station.x) || null,
    y: Number(station.y) || null,
    distance: station.distance == null ? null : Number(station.distance),
    city: 'gg'
  };
}

// 정류소에 도착 예정인 버스 목록을 불러오는 함수 (곧 오는 순서로 정렬)
// 서울 정류소는 서울 API(정류소 번호 arsId), 그 밖은 경기 API(stationId) — 예전에 저장된 정류소는 city가 없어서 경기로 처리
async function fetchArrivals(station) {
  const arrivals = station.city === 'seoul'
    ? (await fetchSeoulApi('/stationinfo/getStationByUid', { arsId: station.mobileNo })).map(convertSeoulArrival)
    : toArray((await fetchBusApi('/busarrivalservice/v2/getBusArrivalListv2', { stationId: station.stationId }))?.busArrivalList).map(convertArrival);
  // 첫 버스가 빨리 오는 순 (도착 정보 없는 노선은 맨 뒤)
  return arrivals.sort((a, b) => (a.buses[0]?.seconds ?? Infinity) - (b.buses[0]?.seconds ?? Infinity));
}

// 노선이 지나는 정류소를 순서대로 불러오는 함수
// 경기: 경기도_버스노선 조회 / 서울: 서울특별시_노선정보조회 활용신청 필요
async function fetchRouteStops(routeId, city) {
  if (city === 'seoul') {
    const list = await fetchSeoulApi('/busRouteInfo/getStaionByRoute', { busRouteId: routeId }).catch(error => {
      throw error.message.includes('활용신청') ? new Error('서울 노선도는 공공데이터포털 "서울특별시_노선정보조회 서비스" 활용신청이 필요해요.') : error;
    });
    return list.map(stop => ({
      stationId: String(stop.station), stationName: stop.stationNm, mobileNo: String(stop.arsId ?? '').trim(),
      x: Number(stop.gpsX) || null, y: Number(stop.gpsY) || null, seq: Number(stop.seq), turn: stop.transYn === 'Y'
    })).sort((a, b) => a.seq - b.seq);
  }
  const body = await fetchBusApi('/busrouteservice/v2/getBusRouteStationListv2', { routeId });
  return toArray(body?.busRouteStationList)
    .map(stop => ({ ...convertStation(stop), seq: Number(stop.stationSeq), turn: stop.turnYn === 'Y' }))
    .sort((a, b) => a.seq - b.seq);
}

// 노선 위 버스들의 실시간 위치를 불러오는 함수
// 경기: 경기도_버스위치정보 조회 (좌표 없이 '몇 번째 정류소'만 줌 → 그 정류소에 표시, 출발했으면 다음 정류소까지 도로의 중간)
// 서울: 서울특별시_버스위치정보조회 (GPS 좌표를 줌)
async function fetchBusPositions({ routeId, city, stops, path, stopPathIndex }) {
  const stopAt = seq => stops.find(stop => stop.seq === seq);
  if (city === 'seoul') {
    const list = await fetchSeoulApi('/buspos/getBusPosByRtid', { busRouteId: routeId }).catch(error => {
      throw error.message.includes('활용신청') ? new Error('서울 버스 위치는 "서울특별시_버스위치정보조회 서비스" 활용신청이 필요해요.') : error;
    });
    return list.map(bus => ({
      plateNo: bus.plainNo || '', seq: Number(bus.sectOrd), lat: Number(bus.gpsY), lng: Number(bus.gpsX),
      lowFloor: String(bus.busType) === '1', crowded: SEOUL_CROWD_NAMES[bus.congetion] || null, seats: null,
      atStop: String(bus.stopFlag) === '1'
    })).filter(bus => bus.lat && bus.lng);
  }
  const body = await fetchBusApi('/buslocationservice/v2/getBusLocationListv2', { routeId });
  return toArray(body?.busLocationList).map(bus => {
    const seq = Number(bus.stationSeq);
    const here = stopAt(seq), next = stopAt(seq + 1);
    // stateCd 1 = 정류소 도착, 0 = 교차로 통과·2 = 출발 → 다음 정류소로 가는 중이니 두 정류소 사이 도로 위에 표시
    const between = Number(bus.stateCd) !== 1 && next?.x;
    if (!here?.x) return null;
    const onRoad = stopPathIndex?.has(seq) ? path[stopPathIndex.get(seq)] : [here.y, here.x];
    const [lat, lng] = between
      ? (pathMidpoint(path, stopPathIndex?.get(seq), stopPathIndex?.get(seq + 1)) ?? [(here.y + next.y) / 2, (here.x + next.x) / 2])
      : onRoad;
    const seats = Number(bus.remainSeatCnt);
    return {
      plateNo: bus.plateNo || '', seq, lat, lng,
      lowFloor: Number(bus.lowPlate) === 1, crowded: CROWD_NAMES[bus.crowded] || null,
      seats: seats >= 0 && SEAT_ROUTE_TYPES.includes(Number(bus.routeTypeCd)) ? seats : null,
      atStop: Number(bus.stateCd) === 1
    };
  }).filter(Boolean);
}

// 정류소마다 도로 경로(path) 위 가장 가까운 점의 번호를 구함 (seq → path 번호)
// 왕복 노선은 같은 곳을 두 번 지나므로 앞 정류소 이후 구간에서만 찾음
// shortcut: 순서대로 찾는 근사라 경로와 정류소 순서가 크게 어긋나는 노선은 틀릴 수 있음, 그럴 땐 직선 중간점으로 돌아감
function snapStopsToPath(stops, path) {
  if (!path?.length) return null;
  const index = new Map();
  let from = 0;
  for (const stop of stops) {
    if (!stop.x) continue;
    let best = -1, bestDist = Infinity;
    for (let i = from; i < path.length; i++) {
      const d = (path[i][0] - stop.y) ** 2 + (path[i][1] - stop.x) ** 2;
      if (d < bestDist) { bestDist = d; best = i; }
    }
    if (best < 0 || bestDist > 0.003 ** 2) continue;   // 300m 넘게 떨어지면 엉뚱한 점이라 보고 건너뜀
    index.set(stop.seq, best);
    from = best;
  }
  return index;
}

// path[a]~path[b] 도로를 따라 거리의 절반이 되는 점 [위도, 경도]
function pathMidpoint(path, a, b) {
  if (!path || a == null || b == null || b <= a) return null;
  const seg = [];
  let total = 0;
  for (let i = a; i < b; i++) { const d = Math.hypot(path[i + 1][0] - path[i][0], path[i + 1][1] - path[i][1]); seg.push(d); total += d; }
  let left = total / 2;
  for (let i = a; i < b; i++) {
    const d = seg[i - a];
    if (left <= d) { const t = d ? left / d : 0; return [path[i][0] + (path[i + 1][0] - path[i][0]) * t, path[i][1] + (path[i + 1][1] - path[i][1]) * t]; }
    left -= d;
  }
  return path[b];
}

// 노선의 실제 도로 경로를 [위도, 경도] 목록으로 불러오는 함수
// 경기: 노선형상정보목록조회 / 서울: getRoutePath (목록 이름은 getRoutePathList)
async function fetchRoutePath(routeId, city) {
  if (city === 'seoul') {
    const list = await fetchSeoulApi('/busRouteInfo/getRoutePath', { busRouteId: routeId });
    return list.sort((a, b) => Number(a.no) - Number(b.no)).map(point => [Number(point.gpsY), Number(point.gpsX)]).filter(([lat, lng]) => lat && lng);
  }
  const body = await fetchBusApi('/busrouteservice/v2/getBusRouteLineListv2', { routeId });
  return toArray(body?.busRouteLineList).sort((a, b) => a.lineSeq - b.lineSeq).map(point => [Number(point.y), Number(point.x)]).filter(([lat, lng]) => lat && lng);
}

// ===== ③ 자료 정리 =====

// API가 결과가 하나면 배열 대신 객체 하나를 주는 경우가 있어서 항상 배열로 맞추는 함수
function toArray(value) {
  // 없으면 빈 배열, 배열이면 그대로, 하나면 배열로 감쌈
  return value == null ? [] : Array.isArray(value) ? value : [value];
}

// 빈 값인지 확인 (API는 정보가 없으면 빈 문자열을 줌)
function isBlank(value) {
  return value === '' || value == null;
}

// 노선 하나의 도착정보를 화면용 모양으로 바꾸는 함수
function convertArrival(raw) {
  // 노선 종류 이름과 색 (모르는 종류면 "기타")
  const [typeName, color] = ROUTE_TYPES[raw.routeTypeCd] || ['기타', 'gray'];
  // 좌석 수를 보여줄 노선인지
  const showSeats = SEAT_ROUTE_TYPES.includes(raw.routeTypeCd);
  // 첫 번째·두 번째 버스 정리 (정보가 없는 버스는 빼기)
  const buses = [1, 2].map(n => {
    // 도착 예정 시간이 없으면 이 버스는 없음
    if (isBlank(raw[`predictTimeSec${n}`]) && isBlank(raw[`predictTime${n}`])) return null;
    // 남은 좌석 (-1 은 정보 없음)
    const seats = Number(raw[`remainSeatCnt${n}`]);
    // 화면에 쓸 버스 정보
    return {
      seconds: isBlank(raw[`predictTimeSec${n}`]) ? Number(raw[`predictTime${n}`]) * 60 : Number(raw[`predictTimeSec${n}`]),
      stopsAway: Number(raw[`locationNo${n}`]) || 0,
      currentStation: raw[`stationNm${n}`] || '',
      plateNo: raw[`plateNo${n}`] || '',
      lowFloor: Number(raw[`lowPlate${n}`]) === 1,
      doubleDecker: Number(raw[`lowPlate${n}`]) === 2,
      seats: showSeats && seats >= 0 ? seats : null,
      crowded: CROWD_NAMES[raw[`crowded${n}`]] || null
    };
  }).filter(Boolean);
  // 노선 정보 반환 (노선 번호는 숫자로 올 때도 있어서 글자로 통일)
  return { routeId: String(raw.routeId), routeName: String(raw.routeName), typeName, color, destination: raw.routeDestName || '', flag: raw.flag, buses, city: 'gg' };
}

// 서울 노선 종류 (routeType) → [이름, 색]
const SEOUL_ROUTE_TYPES = {
  1: ['공항', 'sky'], 2: ['마을', 'green'], 3: ['간선', 'blue'], 4: ['지선', 'green'], 5: ['순환', 'yellow'], 6: ['광역', 'red'],
  7: ['인천', 'sky'], 8: ['경기', 'gray'], 9: ['폐지', 'gray'], 0: ['공용', 'gray'], 14: ['한강', 'sky'], 15: ['심야', 'purple']
};
// 서울 혼잡도 코드 (3~6)
const SEOUL_CROWD_NAMES = { 3: '여유', 4: '보통', 5: '혼잡', 6: '매우혼잡' };

// 서울 도착정보 한 노선 → 화면용 (경기 것과 같은 모양)
// arrmsg 예: "3분12초후[2번째 전]", "곧 도착", "운행종료", "출발대기"
function convertSeoulArrival(raw) {
  const [typeName, color] = SEOUL_ROUTE_TYPES[raw.routeType] || ['기타', 'gray'];
  const buses = [1, 2].map(n => {
    const message = String(raw[`arrmsg${n}`] || '');
    const soon = message.includes('곧 도착');
    if (!soon && !/[분초]/.test(message)) return null;   // 운행종료·출발대기 등은 버스 없음
    const stops = message.match(/\[(\d+)번째 전\]/);
    return {
      seconds: soon ? Math.min(Number(raw[`traTime${n}`]) || 30, 60) : Number(raw[`traTime${n}`]) || 0,
      stopsAway: stops ? Number(stops[1]) : 0,
      currentStation: String(raw[`stationNm${n}`] || '').trim(),
      plateNo: raw[`plainNo${n}`] || '',
      lowFloor: String(raw[`busType${n}`]) === '1',
      doubleDecker: false,
      seats: null,
      crowded: SEOUL_CROWD_NAMES[raw[`congestion${n}`]] || null
    };
  }).filter(Boolean);
  return { routeId: String(raw.busRouteId), routeName: String(raw.rtNm), typeName, color, destination: raw.adirection || '', flag: null, flagText: raw.arrmsg1 || '', buses,
    // 노선도 조회처: 경기 버스(routeType 8)는 노선 번호가 경기 것이라 경기 노선 API로
    city: String(raw.routeType) === '8' ? 'gg' : 'seoul' };
}

// ===== ④ 정류소 검색 =====

// 검색 폼을 제출했을 때 실행되는 함수
async function handleSearchSubmit(event) {
  // 페이지 새로고침 막기
  event.preventDefault();
  // 검색어 (앞뒤 공백 제거)
  const keyword = document.getElementById('stationSearchInput').value.trim();
  // 비어 있으면 안내만
  if (!keyword) { showToast('정류소 이름을 입력해 주세요.'); return; }
  // 결과 카드 열고 로딩 표시
  showStationLoading(`'${keyword}' 찾는 중…`);
  try {
    // 정류소 검색
    const stations = await searchStations(keyword);
    // 결과 그리기 (없으면 안내)
    renderStationList(stations, stations.length ? `'${keyword}' 정류소 ${stations.length}곳` : `'${keyword}'와 일치하는 정류소가 없어요. 이름을 줄여서 검색해 보세요.`);
  } catch (error) {
    // 실패 안내 (빈 결과로 오해하지 않도록 이유를 보여줌)
    console.warn('정류소 검색 실패:', error);
    renderStationList([], `검색하지 못했어요: ${error.message}`);
  }
}

// 위치 오류 번호 → 안내 문구 (1: 권한 거부, 2: 위치 모름, 3: 시간 초과)
const LOCATION_ERROR_MESSAGES = { 1: '위치 권한이 꺼져 있어요. 브라우저 주소창의 위치 권한을 허용해 주세요.', 2: '현재 위치를 알 수 없어요. 잠시 후 다시 시도해 주세요.', 3: '위치를 찾는 데 시간이 너무 걸려요. 다시 시도해 주세요.' };

// 현재 위치를 받아 myPosition 에 기억하는 함수 (브라우저가 위치 권한을 물어봄, 10초 제한, 1분 안의 위치는 재사용)
async function locateMe() {
  // 위치 기능이 없는 브라우저
  if (!navigator.geolocation) throw new Error('이 브라우저는 위치 기능을 지원하지 않아요.');
  // 위치 받기
  const position = await new Promise((resolve, reject) => navigator.geolocation.getCurrentPosition(resolve, reject, { enableHighAccuracy: true, timeout: 10000, maximumAge: 60000 }));
  // 위도·경도·오차(m) 기억
  myPosition = { latitude: position.coords.latitude, longitude: position.coords.longitude, accuracy: position.coords.accuracy || 0 };
  // 정류소 이름 아래 거리 갱신
  renderArrivalSub();
  return myPosition;
}

// 현재 위치 주변 정류소를 찾는 함수 ("내 주변 정류장" 버튼)
async function handleNearbyClick() {
  // 버튼 로딩 표시 + 결과 카드 로딩
  const nearbyButton = document.getElementById('nearbyButton');
  nearbyButton.classList.add('is-locating');
  nearbyButton.disabled = true;
  showStationLoading('현재 위치를 확인하는 중…');
  try {
    // 현재 위치 받기
    await locateMe();
    // 위치를 받았으면 주변 정류소 조회
    resultSummary.textContent = '주변 정류소를 찾는 중…';
    const stations = await searchNearbyStations(myPosition.longitude, myPosition.latitude);
    // 결과 그리기
    renderStationList(stations, stations.length ? `내 주변 정류소 ${stations.length}곳 · 가까운 순` : '주변에 정류소가 없어요. 이름으로 검색해 보세요.');
  } catch (error) {
    // 위치 오류(code 1~3)는 이유별 안내, 그 밖에는 API 오류 안내
    console.warn('주변 정류소 찾기 실패:', error);
    renderStationList([], LOCATION_ERROR_MESSAGES[error.code] || `주변 정류소를 불러오지 못했어요: ${error.message}`);
  } finally {
    // 버튼 원래대로
    nearbyButton.classList.remove('is-locating');
    nearbyButton.disabled = false;
  }
}

// 정류소 결과 카드를 열고 로딩 뼈대를 보여주는 함수
function showStationLoading(message) {
  resultCard.hidden = false;
  resultSummary.textContent = message;
  stationList.innerHTML = '<li class="skeleton"></li><li class="skeleton"></li><li class="skeleton"></li>';
}

// 정류소 목록을 그리는 함수 (검색·주변 조회 공통, 거리가 있으면 오른쪽에 표시)
function renderStationList(stations, summary) {
  // 결과 안내
  resultSummary.textContent = summary;
  // 정류소 모음에 등록 + 지도용 목록 기억
  stations.forEach(station => knownStations.set(station.stationId, station));
  listedStations = stations;
  // 목록 그리기
  stationList.innerHTML = stations.map((station, index) => `
    <li style="--delay:${Math.min(index, 12) * 40}ms">
      <button type="button" class="station-button" data-station-id="${escapeHtml(station.stationId)}">
        <span class="station-name">${escapeHtml(station.stationName)}</span>
        <span class="station-sub">${station.mobileNo ? `${escapeHtml(station.mobileNo)} · ` : ''}${escapeHtml(station.regionName || '')}</span>
        ${station.distance !== null ? `<span class="station-distance">${formatDistance(station.distance)}</span>` : `<span class="station-arrow">${icon('chevron')}</span>`}
      </button>
    </li>`).join('');
  // 지금 보고 있는 정류소 표시 유지
  document.querySelectorAll('.station-button').forEach(button => button.classList.toggle('is-selected', button.dataset.stationId === currentStation?.stationId));
}

// 거리(m)를 "45m" / "1.2km"로 바꾸는 함수
function formatDistance(meters) {
  return meters < 1000 ? `${Math.round(meters)}m` : `${(meters / 1000).toFixed(1)}km`;
}

// ===== ⑤ 도착정보 =====

// 정류소를 선택했을 때 실행되는 함수 (scrollToArrivals: 사용자가 직접 눌렀을 때만 도착정보로 스크롤)
function selectStation(station, scrollToArrivals = false) {
  // 지금 보는 정류소로 기록하고 다음 접속 때도 열리도록 저장
  currentStation = station;
  closeRoute();
  saveToStorage(LAST_STATION_KEY, station);
  // 이전 정류소 자료 지우기
  lastArrivals = null;
  renderStats(null);
  // 제목·부제목 바꾸기
  document.getElementById('arrivalTitle').textContent = station.stationName;
  renderArrivalSub();
  // 즐겨찾기·새로고침 버튼 보이기
  document.getElementById('arrivalActions').hidden = false;
  // 지도에 정류소 위치 표시
  showStationOnMap(station);
  updateFavoriteButton();
  // 선택된 정류소 목록 표시
  document.querySelectorAll('.station-button').forEach(button => button.classList.toggle('is-selected', button.dataset.stationId === station.stationId));
  // 휴대폰처럼 위아래 배치일 때는 도착정보로 스크롤
  if (scrollToArrivals && window.matchMedia('(max-width: 900px)').matches) document.getElementById('arrivalColumn').scrollIntoView({ behavior: 'smooth' });
  // 도착정보 불러오기
  loadArrivals();
}

// 정류소 이름 아래 줄(정류소 번호 · 내 위치에서 거리)을 그리는 함수
function renderArrivalSub() {
  // 정류소를 고르지 않았으면 할 일 없음
  if (!currentStation) return;
  // 정류소 번호
  const numberText = currentStation.mobileNo ? `정류소 번호 ${currentStation.mobileNo}` : '정류소 번호 정보 없음';
  // 내 위치에서 거리 (모르면 빈칸)
  const distance = getMyDistanceText();
  // 화면에 반영
  document.getElementById('arrivalSub').textContent = numberText + (distance ? ` · 내 위치에서 ${distance}` : '');
  // 요약 칸의 거리도 함께 갱신
  document.getElementById('statDistance').innerHTML = distance || '<small>지도에서 내 위치 확인</small>';
}

// 내 위치와 지금 정류소 사이 직선거리 글자 ("74m"), 둘 중 하나라도 모르면 null
function getMyDistanceText() {
  // 내 위치·정류소 좌표·지도 프로그램(거리 계산용)이 모두 있어야 계산 가능
  if (!myPosition || !currentStation?.x || typeof kakao === 'undefined') return null;
  const line = new kakao.maps.Polyline({ path: [latLng(myPosition.latitude, myPosition.longitude), latLng(currentStation.y, currentStation.x)] });
  return formatDistance(line.getLength());
}

// 요약 숫자 3칸(노선 수·5분 안 도착·가장 먼저 오는 버스)을 그리는 함수 (arrivalData 가 없으면 "—")
function renderStats(arrivalData) {
  // 요소들
  const routesElement = document.getElementById('statRoutes');
  const soonElement = document.getElementById('statSoon');
  const firstElement = document.getElementById('statFirst');
  // 자료가 없으면 비움
  if (!arrivalData) { routesElement.textContent = soonElement.textContent = firstElement.textContent = '—'; return; }
  // 도착 정보가 있는 노선만
  const { arrivals, fetchedAt } = arrivalData;
  const runningRoutes = arrivals.filter(route => route.buses.length > 0);
  // 노선 수: "도착 예정 / 전체"
  routesElement.innerHTML = `${runningRoutes.length}<small> / ${arrivals.length}개</small>`;
  // 5분(300초) 안에 오는 버스 수 (노선마다 두 대까지)
  soonElement.innerHTML = `${arrivals.flatMap(route => route.buses).filter(bus => bus.seconds <= 300).length}<small>대</small>`;
  // 가장 먼저 오는 버스 (목록이 이미 빠른 순으로 정렬돼 있음) — 남은 시간은 1초마다 줄어듦
  const first = runningRoutes[0];
  firstElement.innerHTML = first ? `<span class="stat-route route-${first.color}">${escapeHtml(first.routeName)}</span><b data-arrive-at="${fetchedAt + first.buses[0].seconds * 1000}"></b>` : '<small>도착 예정 없음</small>';
  // 남은 시간 글자 바로 채우기
  updateCountdowns();
}

// 지금 정류소의 도착정보를 불러와 그리는 함수
async function loadArrivals() {
  // 정류소를 고르지 않았으면 할 일 없음
  if (!currentStation) return;
  // 예약된 자동 새로고침 취소 (중복 방지)
  clearTimeout(refreshTimer);
  // 이번 요청 번호
  const requestNumber = ++latestArrivalRequest;
  // 처음 불러오는 거면 뼈대, 갱신이면 기존 목록 유지 + "갱신 중" 표시
  if (!lastArrivals) busList.innerHTML = '<li class="skeleton bus-skeleton"></li><li class="skeleton bus-skeleton"></li><li class="skeleton bus-skeleton"></li>';
  renderMeta('loading');
  // 새로고침 아이콘 회전
  refreshButton.classList.add('is-spinning');
  try {
    // 도착정보 요청
    const arrivals = await fetchArrivals(currentStation);
    // 그 사이 다른 정류소를 골랐으면 무시
    if (requestNumber !== latestArrivalRequest) return;
    // 처음 그리는 것인지 기억 (처음만 등장 애니메이션)
    const isFirstRender = !lastArrivals;
    // 성공 자료 저장 (받은 시각 포함 → 카운트다운 기준)
    lastArrivals = { arrivals, fetchedAt: Date.now() };
    // 목록·상태 그리기
    renderArrivals(lastArrivals, isFirstRender);
    renderStats(lastArrivals);
    renderMeta('ok');
  } catch (error) {
    // 옛 응답이면 무시
    if (requestNumber !== latestArrivalRequest) return;
    // 오류 기록
    console.warn('도착정보 불러오기 실패:', error);
    // 이전 자료가 있으면 계속 보여주고 "갱신 실패" 표시, 없으면 사용 불가 안내
    if (lastArrivals) renderMeta('failed-with-previous');
    else {
      renderMeta('failed');
      busList.innerHTML = `<li class="empty-state"><div class="empty-illustration is-error">${icon('offline')}</div><p>도착정보를 받을 수 없어요</p><p class="muted small">${escapeHtml(error.message)}</p><button type="button" class="pill-button" id="retryButton">다시 시도</button></li>`;
      document.getElementById('retryButton').addEventListener('click', loadArrivals);
    }
  } finally {
    // 최신 요청일 때만 마무리 (아이콘 멈춤 + 다음 자동 새로고침 예약)
    if (requestNumber === latestArrivalRequest) {
      refreshButton.classList.remove('is-spinning');
      scheduleNextRefresh();
    }
  }
}

// 도착정보 목록을 그리는 함수
function renderArrivals({ arrivals, fetchedAt }, animate) {
  // 노선도를 보고 있는 동안에는 자동 새로고침이 목록을 덮어쓰지 않게
  if (currentRoute) return;
  // 이 정류소를 지나는 노선이 없으면 안내 (0건과 오류를 구분)
  if (arrivals.length === 0) {
    busList.innerHTML = '<li class="empty-state"><div class="empty-illustration">' + icon('moon') + '</div><p>이 정류소에 도착 예정인 버스가 없어요</p><p class="muted small">운행 시간이 아니거나 지나는 노선이 없어요.</p></li>';
    return;
  }
  // 노선마다 카드 하나
  busList.innerHTML = arrivals.map((route, index) => {
    // 첫 번째·두 번째 버스
    const [first, second] = route.buses;
    // 카드 HTML (처음 그릴 때만 순서대로 떠오르는 애니메이션)
    return `
      <li class="bus-card route-${route.color} ${animate ? 'is-entering' : ''}" style="--delay:${Math.min(index, 10) * 60}ms">
        <div class="route-info">
          <span class="route-badge"><small>${escapeHtml(route.typeName)}</small>${escapeHtml(route.routeName)}</span>
          <span class="route-dest">${route.destination ? `${escapeHtml(route.destination)} 방면` : ''}</span>
          <button type="button" class="route-map-button" data-route-id="${escapeHtml(route.routeId)}" data-route-name="${escapeHtml(route.routeName)}" data-route-color="${route.color}" data-route-city="${route.city}">${icon('route')}노선도</button>
        </div>
        ${first ? renderFirstBus(first, fetchedAt) : `<p class="eta-none">${escapeHtml(FLAG_NAMES[route.flag] || route.flagText || '도착 정보 없음')}</p>`}
        ${second ? `<p class="next-bus">다음 버스 <b data-arrive-at="${fetchedAt + second.seconds * 1000}"></b> · ${second.stopsAway}정류장 전${second.seats !== null ? ` · 좌석 ${second.seats}` : ''}</p>` : ''}
      </li>`;
  }).join('');
  // 카운트다운 글자 바로 채우기
  updateCountdowns();
}

// 첫 번째로 오는 버스의 큰 표시를 만드는 함수
function renderFirstBus(bus, fetchedAt) {
  // 버스가 정류소에 얼마나 가까운지 (10정류장 전 = 0, 도착 = 1) → 작은 길 위 버스 위치
  const progress = Math.max(0.04, 1 - Math.min(bus.stopsAway, 10) / 10);
  // 작은 배지들 (저상·2층·좌석·혼잡도)
  const badges = [
    bus.lowFloor ? `<span class="tag tag-low">${icon('wheelchair')}저상</span>` : '',
    bus.doubleDecker ? '<span class="tag">2층</span>' : '',
    bus.seats !== null ? `<span class="tag ${bus.seats <= 5 ? 'tag-warn' : ''}">좌석 ${bus.seats}</span>` : '',
    bus.crowded ? `<span class="tag crowd-${escapeHtml(bus.crowded)}">${escapeHtml(bus.crowded)}</span>` : ''
  ].join('');
  // 표시 HTML
  return `
    <div class="eta">
      <b class="eta-time" data-arrive-at="${fetchedAt + bus.seconds * 1000}"></b>
      <span class="eta-detail">${bus.stopsAway}정류장 전${bus.currentStation ? ` · ${escapeHtml(bus.currentStation)}` : ''}</span>
    </div>
    <div class="bus-track" style="--progress:${progress}" aria-hidden="true"><span class="track-line"></span><span class="track-bus">${icon('bus')}</span><span class="track-stop">${icon('stop')}</span></div>
    ${badges ? `<div class="tags">${badges}</div>` : ''}`;
}

// 출처·확인 시각·갱신 상태 표시줄을 그리는 함수
function renderMeta(state) {
  // 상태별 칩
  const statusChip = {
    loading: '<span class="chip is-loading"><i class="pulse-dot"></i>갱신 중…</span>',
    ok: '<span class="chip is-ok"><i class="pulse-dot"></i>실시간</span>',
    failed: `<span class="chip is-error">${icon('alert')}자료를 받을 수 없음</span>`,
    'failed-with-previous': `<span class="chip is-error">${icon('alert')}갱신 실패 · 이전 자료예요</span>`
  }[state];
  // 마지막으로 성공한 시각
  const checked = lastArrivals ? new Date(lastArrivals.fetchedAt).toLocaleTimeString('ko-KR') : '확인 불가';
  // 표시줄 그리기
  arrivalMeta.innerHTML = `${statusChip}<span class="chip">출처 · ${currentStation?.city === 'seoul' ? '서울시 버스정보' : '경기도 버스정보'}</span><span class="chip">마지막 확인 · ${checked}</span><span class="chip">${REFRESH_SECONDS}초마다 자동 새로고침</span>`;
}

// ===== ⑥ 자동 새로고침·카운트다운 =====

// 다음 자동 새로고침을 예약하는 함수 (새로고침 버튼 둘레 원이 줄어드는 애니메이션도 다시 시작)
function scheduleNextRefresh() {
  // 이전 예약 취소
  clearTimeout(refreshTimer);
  // 탭이 안 보이면 예약하지 않음 (보이면 다시 시작 — 호출 수 절약)
  if (document.hidden || !currentStation) return;
  // 원 애니메이션 다시 시작 (클래스를 뗐다 붙임)
  refreshButton.classList.remove('is-counting');
  void refreshButton.offsetWidth;
  refreshButton.style.setProperty('--refresh-seconds', `${REFRESH_SECONDS}s`);
  refreshButton.classList.add('is-counting');
  // 예약
  refreshTimer = setTimeout(loadArrivals, REFRESH_SECONDS * 1000);
}

// 남은 초를 "3분 05초" / "곧 도착" 글자로 바꾸는 함수
function formatRemaining(seconds) {
  // 1분 이내면 "곧 도착"
  if (seconds <= 60) return '곧 도착';
  // 분·초 계산
  const minutes = Math.floor(seconds / 60);
  // 10분 이상이면 분만, 아니면 초까지
  return minutes >= 10 ? `${minutes}분` : `${minutes}분 ${String(Math.floor(seconds % 60)).padStart(2, '0')}초`;
}

// 화면의 모든 도착 시간 글자를 지금 시각 기준으로 다시 쓰는 함수 (1초마다 실행)
function updateCountdowns() {
  // 지금 시각
  const now = Date.now();
  // 도착 시각이 적힌 모든 요소
  document.querySelectorAll('[data-arrive-at]').forEach(element => {
    // 남은 초
    const seconds = (Number(element.dataset.arriveAt) - now) / 1000;
    // 글자 바꾸기
    element.textContent = formatRemaining(seconds);
    // 곧 도착이면 강조 (깜빡임)
    element.classList.toggle('is-soon', seconds <= 60);
  });
}

// 상단 시계를 갱신하는 함수
function updateClock() {
  document.getElementById('clock').textContent = new Date().toLocaleTimeString('ko-KR', { hour: '2-digit', minute: '2-digit', second: '2-digit' });
}

// ===== ⑥-2 지도 =====

// ----- 카카오맵 도우미 -----
// 위도·경도 → 카카오 좌표
const latLng = (lat, lng) => new kakao.maps.LatLng(lat, lng);

// 지도 위에 HTML 표시(핀·점·버스) 하나를 올리고 layer 배열에 담음 (나중에 clearLayer 로 한꺼번에 지움)
function addOverlay(layer, lat, lng, html, { className = '', title = '', onClick = null, zIndex = 0, yAnchor = 0.5 } = {}) {
  const element = document.createElement('div');
  element.className = className;
  element.innerHTML = html;
  if (title) element.title = title;
  if (onClick) { element.style.cursor = 'pointer'; element.addEventListener('click', onClick); }
  const overlay = new kakao.maps.CustomOverlay({ position: latLng(lat, lng), content: element, xAnchor: 0.5, yAnchor, zIndex, clickable: true });
  overlay.setMap(stationMap);
  layer.push(overlay);
  return overlay;
}

// 묶음에 담긴 표시·선·원을 모두 지도에서 내림
function clearLayer(layer) {
  layer.forEach(item => item.setMap(null));
  layer.length = 0;
}

// 지도 이동 (level: 카카오 확대 단계, 숫자가 작을수록 가까이. 움직임 줄이기 설정이면 바로)
function moveMap(lat, lng, level) {
  const animate = !window.matchMedia('(prefers-reduced-motion: reduce)').matches;
  if (stationMap.getLevel() !== level) stationMap.setLevel(level, { animate });
  if (animate) stationMap.panTo(latLng(lat, lng)); else stationMap.setCenter(latLng(lat, lng));
}

// 점들이 한 화면에 다 들어오게 맞춤 (points: [[위도, 경도], ...], minLevel 보다 더 가까이는 안 감)
function fitMap(points, padding = 40, minLevel = 3) {
  const bounds = new kakao.maps.LatLngBounds();
  points.forEach(([lat, lng]) => bounds.extend(latLng(lat, lng)));
  stationMap.setBounds(bounds, padding, padding, padding, padding);
  if (stationMap.getLevel() < minLevel) stationMap.setLevel(minLevel);
}

// 선택한 정류소를 지도 가운데에 표시하는 함수 (결과 목록의 다른 정류소·내 위치도 함께)
function showStationOnMap(station, moveToStation = true) {
  // 지도 상자
  const mapBox = document.getElementById('stationMap');
  // 카카오맵을 못 불러왔거나(인터넷 끊김, 등록 안 된 주소 등) 좌표가 없는 정류소면 지도 숨김
  // (좌표 저장 전에 만든 즐겨찾기는 좌표가 없음 → 다시 검색해서 즐겨찾기하면 표시됨)
  // 길찾기 버튼은 좌표만 있으면 보임 (카카오맵 페이지로 넘어가므로 지도가 없어도 됨)
  document.getElementById('routeGuideButton').hidden = !station.x || !station.y;
  if (typeof kakao === 'undefined' || !kakao.maps?.Map || !station.x || !station.y) { mapBox.hidden = true; return; }
  // 지도 보이기
  mapBox.hidden = false;
  // 처음 만드는 지도인지 (처음엔 날아갈 출발점이 없어서 바로 위치를 정해야 함)
  const isNewMap = !stationMap;
  // 처음 한 번만 지도 만들기 (마우스 휠 확대는 페이지 스크롤과 겹쳐서 끔, 확대 버튼은 그대로)
  if (isNewMap) {
    stationMap = new kakao.maps.Map(mapBox, { center: latLng(station.y, station.x), level: 3 });
    stationMap.setZoomable(false);
    stationMap.addControl(new kakao.maps.ZoomControl(), kakao.maps.ControlPosition.RIGHT);
    // 지도 오른쪽 위 "내 위치 보기" 버튼
    addLocateButton(mapBox);
  }
  // 숨겨져 있다가 보이면 크기를 다시 계산해야 지도가 깨지지 않음
  stationMap.relayout();
  // 이전 표시 지우기
  clearLayer(mapMarkers);
  // 결과 목록의 다른 정류소: 작은 점 (누르면 그 정류소로 이동)
  listedStations.filter(other => other.x && other.y && other.stationId !== station.stationId).forEach(other => {
    addOverlay(mapMarkers, other.y, other.x, '', { className: 'map-dot', title: other.stationName, onClick: () => selectStation(other) });
  });
  // 내 위치 (알고 있으면)
  drawMyPosition();
  // 선택한 정류소: 큰 핀 + 퍼지는 원 + 늘 보이는 이름 말풍선
  addOverlay(mapMarkers, station.y, station.x, `<span>${icon('bus')}</span><div class="map-label">${escapeHtml(station.stationName)}</div>`,
    { className: 'map-pin', title: station.stationName, zIndex: 10, yAnchor: 40 / 44 });
  // 두 번째 정류소부터는 부드럽게 이동
  if (isNewMap || !moveToStation) return;
  moveMap(station.y, station.x, 3);
}

// 내 위치를 지도에 그리는 함수 (오차 범위 원 + 파란 점)
function drawMyPosition() {
  // 위치를 모르거나 지도가 없으면 생략
  if (!myPosition || !stationMap) return;
  // 오차 범위 (옅은 파란 원, 오차가 클수록 큼)
  if (myPosition.accuracy) {
    const circle = new kakao.maps.Circle({ center: latLng(myPosition.latitude, myPosition.longitude), radius: myPosition.accuracy,
      strokeWeight: 1, strokeColor: '#2563eb', strokeOpacity: 1, fillColor: '#3b82f6', fillOpacity: 0.12 });
    circle.setMap(stationMap);
    mapMarkers.push(circle);
  }
  // 파란 점
  addOverlay(mapMarkers, myPosition.latitude, myPosition.longitude, '', { className: 'map-me', title: '내 위치', zIndex: 5 });
}

// 지도 오른쪽 위에 "내 위치 보기" 버튼을 붙이는 함수
function addLocateButton(mapBox) {
  const button = document.createElement('button');
  button.type = 'button';
  button.className = 'locate-button';
  button.id = 'locateButton';
  button.innerHTML = icon('locate');
  button.title = '내 위치 보기';
  button.setAttribute('aria-label', '내 위치 보기');
  // 누르면 내 위치 보기
  button.addEventListener('click', showMyLocation);
  mapBox.appendChild(button);
}

// "길찾기" 버튼: 내 위치 → 지금 정류소 카카오맵 길찾기를 새 탭으로 엶 (이름의 , / 는 주소 구분자라 공백으로)
async function openRouteGuide() {
  if (!currentStation?.x) return;
  // 새 탭은 클릭 순간에 열어야 팝업 차단에 안 걸림 → 먼저 열고 위치를 받은 뒤 주소를 넣음
  const win = window.open('', '_blank');
  const button = document.getElementById('routeGuideButton');
  button.disabled = true;
  let from = myPosition;
  if (!from) { try { from = await locateMe(); } catch (error) { /* 위치를 못 받으면 도착지만 넣어 열고, 출발지는 카카오맵에서 고름 */ } }
  button.disabled = false;
  const name = (text) => encodeURIComponent(String(text).replace(/[,/]/g, ' '));
  const to = `${name(currentStation.stationName)},${currentStation.y},${currentStation.x}`;
  // 정류소까지는 보통 걸어가므로 도보 길찾기로 엶 (카카오맵에서 다른 수단으로 바꿀 수 있음)
  const url = from ? `https://map.kakao.com/link/by/walk/${name('내 위치')},${from.latitude},${from.longitude}/${to}` : `https://map.kakao.com/link/to/${to}`;
  if (win) { win.opener = null; win.location.href = url; } else location.href = url;
  // 받은 위치도 지도에 표시하고, 내 위치와 정류소가 한 화면에 들어오게
  if (from && stationMap) {
    showStationOnMap(currentStation, false);
    fitMap([[from.latitude, from.longitude], [currentStation.y, currentStation.x]], 60, 3);
  }
}

// "내 위치 보기" 버튼 동작: 위치를 받아 지도에 그리고, 내 위치와 정류소가 한 화면에 들어오게 맞춤
async function showMyLocation() {
  // 버튼 (위치를 찾는 동안 깜빡임)
  const button = document.getElementById('locateButton');
  button.classList.add('is-locating');
  button.disabled = true;
  try {
    // 위치 받기
    await locateMe();
    // 지도 다시 그리기 (내 위치 포함) — 정류소로 날아가지 않도록 표시만 다시 그림
    showStationOnMap(currentStation, false);
    // 내 위치와 정류소를 함께 보이게 (너무 가까우면 17배율까지만)
    fitMap([[myPosition.latitude, myPosition.longitude], [currentStation.y, currentStation.x]], 60, 3);
    // 버튼 켜짐 표시
    button.classList.add('is-active');
  } catch (error) {
    // 실패 이유 알림
    console.warn('내 위치 찾기 실패:', error);
    showToast(LOCATION_ERROR_MESSAGES[error.code] || error.message);
  } finally {
    // 버튼 원래대로
    button.classList.remove('is-locating');
    button.disabled = false;
  }
}

// ===== ⑦ 즐겨찾기 =====

// 저장된 즐겨찾기 목록 불러오기
function loadFavorites() {
  return loadFromStorage(FAVORITES_KEY) || [];
}

// 지금 정류소가 즐겨찾기에 있는지
function isFavorite(stationId) {
  return loadFavorites().some(station => station.stationId === stationId);
}

// 즐겨찾기 추가/해제 버튼 동작
function toggleFavorite() {
  // 정류소가 없으면 무시
  if (!currentStation) return;
  // 이미 있으면 빼고, 없으면 앞에 추가
  const favorites = loadFavorites();
  const exists = isFavorite(currentStation.stationId);
  saveToStorage(FAVORITES_KEY, exists ? favorites.filter(station => station.stationId !== currentStation.stationId) : [currentStation, ...favorites]);
  // 화면 갱신 + 알림
  updateFavoriteButton();
  renderFavorites();
  showToast(exists ? '즐겨찾기에서 뺐어요.' : '즐겨찾기에 추가했어요.');
  // 별이 톡 튀는 애니메이션
  favoriteButton.classList.remove('is-popping');
  void favoriteButton.offsetWidth;
  favoriteButton.classList.add('is-popping');
}

// 즐겨찾기 버튼 모양(빈 별/채운 별)을 지금 상태에 맞추는 함수
function updateFavoriteButton() {
  // 즐겨찾기 여부
  const favorite = currentStation && isFavorite(currentStation.stationId);
  // 모양·이름·상태 갱신
  favoriteButton.classList.toggle('is-active', Boolean(favorite));
  favoriteButton.setAttribute('aria-pressed', String(Boolean(favorite)));
  favoriteButton.setAttribute('aria-label', favorite ? '즐겨찾기에서 빼기' : '즐겨찾기에 추가');
}

// 즐겨찾기 정류소 버튼들을 그리는 함수
function renderFavorites() {
  // 목록 (정류소 모음에도 등록)
  const favorites = loadFavorites();
  favorites.forEach(station => knownStations.set(station.stationId, station));
  // 없으면 안내, 있으면 버튼들
  document.getElementById('favoriteList').innerHTML = favorites.length === 0
    ? '<p class="muted small">정류소에서 별을 누르면 여기에 모여요.</p>'
    : favorites.map(station => `<button type="button" class="favorite-chip" data-station-id="${escapeHtml(station.stationId)}">${escapeHtml(station.stationName)}${station.mobileNo ? ` <small>${escapeHtml(station.mobileNo)}</small>` : ''}</button>`).join('');
}

// ===== ⑧ 공통 도우미 =====

// 직접 그린 아이콘을 불러오는 HTML (index.html 맨 위 아이콘 묶음의 이름, 장식용이라 스크린리더는 건너뜀)
function icon(name, extraClass = '') {
  return `<svg class="icon ${extraClass}" aria-hidden="true"><use href="#i-${name}"></use></svg>`;
}

// 외부 자료를 화면에 넣기 전에 HTML 특수문자를 안전한 글자로 바꾸는 함수 (보안)
function escapeHtml(text) {
  return String(text).replace(/[&<>"']/g, char => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[char]));
}

// 브라우저 저장소에서 읽기 (못 쓰는 환경이거나 값이 깨졌으면 null)
function loadFromStorage(key) {
  try { return JSON.parse(localStorage.getItem(key)); } catch { return null; }
}

// 브라우저 저장소에 쓰기 (실패해도 화면은 계속 동작)
function saveToStorage(key, value) {
  try { localStorage.setItem(key, JSON.stringify(value)); } catch { /* 저장 실패는 무시 */ }
}

// 화면 아래에 알림을 잠깐 띄우는 함수
function showToast(message) {
  const toast = document.getElementById('toast');
  toast.textContent = message;
  toast.classList.add('is-visible');
  clearTimeout(showToast.timer);
  showToast.timer = setTimeout(() => toast.classList.remove('is-visible'), 2200);
}

// 유리 카드 위에서 마우스를 따라 빛 반사가 움직이는 효과 (마우스가 있는 기기만)
function setupGlassShine() {
  // 터치 기기나 움직임 줄이기 설정이면 생략
  if (!window.matchMedia('(pointer: fine)').matches || window.matchMedia('(prefers-reduced-motion: reduce)').matches) return;
  // 마우스가 움직이면 아래에 있는 유리 카드의 빛 위치 갱신
  document.addEventListener('pointermove', event => {
    const glass = event.target.closest('.glass');
    if (!glass) return;
    const rect = glass.getBoundingClientRect();
    glass.style.setProperty('--shine-x', `${event.clientX - rect.left}px`);
    glass.style.setProperty('--shine-y', `${event.clientY - rect.top}px`);
  }, { passive: true });
}

// ===== ⑨ 시작 =====

// 화면 기능을 한꺼번에 연결하는 시작 함수
function startBusApp() {
  // 검색 폼
  document.getElementById('stationSearchForm').addEventListener('submit', handleSearchSubmit);
  // 정류소 목록·즐겨찾기 버튼을 누르면 그 정류소 선택 (화면 전체에 한 번만 연결)
  document.addEventListener('click', event => {
    const button = event.target.closest('[data-station-id]');
    if (button && knownStations.has(button.dataset.stationId)) selectStation(knownStations.get(button.dataset.stationId), true);
  });
  // 내 주변 정류장 버튼
  document.getElementById('nearbyButton').addEventListener('click', handleNearbyClick);
  document.getElementById('routeGuideButton').addEventListener('click', openRouteGuide);
  // 새로고침·즐겨찾기 버튼
  refreshButton.addEventListener('click', loadArrivals);
  busList.addEventListener('click', handleBusListClick);
  favoriteButton.addEventListener('click', toggleFavorite);
  // 탭이 다시 보이면 바로 새로고침, 숨으면 자동 새로고침 멈춤
  document.addEventListener('visibilitychange', () => { if (document.hidden) clearTimeout(refreshTimer); else loadArrivals(); });
  // 1초마다 시계·카운트다운 갱신
  setInterval(() => { updateClock(); updateCountdowns(); }, 1000);
  updateClock();
  // 즐겨찾기 그리기 + 유리 빛 효과
  renderFavorites();
  setupGlassShine();
  // 마지막으로 보던 정류소가 있으면 바로 열기
  const lastStation = loadFromStorage(LAST_STATION_KEY);
  if (lastStation?.stationId) selectStation(lastStation);
  // 아니면 검색칸에 커서
  else document.getElementById('stationSearchInput').focus();
}

// ===== 노선도 =====

// 노선도 버튼: 노선의 정류소를 불러와 지도에 선으로 잇고, 목록 칸에 정류소 순서를 보여줌
async function showRoute(routeId, routeName, color, city) {
  currentRoute = { routeId, routeName, color, city, stops: null };
  busList.innerHTML = `<li class="empty-state"><p>${escapeHtml(routeName)}번 노선도를 불러오는 중…</p></li>`;
  try {
    // 경로(도로 모양)는 없어도 노선도는 보여주도록 실패를 무시
    const [stops, path] = await Promise.all([fetchRouteStops(routeId, city), fetchRoutePath(routeId, city).catch(() => null)]);
    if (currentRoute?.routeId !== routeId) return;   // 그사이 다른 노선·정류소를 골랐으면 버림
    currentRoute.stops = stops;
    currentRoute.path = path;
    currentRoute.stopPathIndex = snapStopsToPath(stops, path);
    renderRouteStops();
    drawRouteOnMap();
    startLiveBuses();
  } catch (error) {
    if (currentRoute?.routeId !== routeId) return;
    console.warn('노선도 불러오기 실패:', error);
    busList.innerHTML = `<li class="route-panel-head"><button type="button" class="route-back">← 도착정보로</button></li><li class="empty-state"><div class="empty-illustration">${icon('alert')}</div><p>노선도를 불러오지 못했어요</p><p class="muted small">${escapeHtml(error.message)}</p></li>`;
  }
}

// 정류소 순서 목록 (지금 정류소는 강조, 회차지는 표시)
function renderRouteStops() {
  const { routeName, color, stops } = currentRoute;
  busList.innerHTML = `
    <li class="route-panel-head route-${color}">
      <button type="button" class="route-back">← 도착정보로</button>
      <span class="route-badge">${escapeHtml(routeName)}</span><span class="muted small">정류소 ${stops.length}곳</span>
      <span class="route-live" id="routeLive"><i class="pulse-dot"></i>버스 위치 확인 중…</span>
    </li>
    ${stops.map(stop => `
      <li class="route-stop route-${color}${stop.stationId === currentStation?.stationId ? ' is-here' : ''}${stop.turn ? ' is-turn' : ''}">
        <button type="button" class="route-stop-button" data-stop-seq="${stop.seq}">
          <span class="route-stop-seq">${stop.seq}</span>
          <span class="route-stop-name">${escapeHtml(stop.stationName)}${stop.turn ? ' <small>회차</small>' : ''}${stop.stationId === currentStation?.stationId ? ' <small>현재 정류소</small>' : ''}</span>
        </button>
      </li>`).join('')}`;
  // 지금 정류소가 목록 가운데 오게 (scrollIntoView는 바깥 페이지까지 움직여서 목록만 스크롤)
  const here = busList.querySelector('.is-here');
  if (here) busList.scrollTop += here.getBoundingClientRect().top - busList.getBoundingClientRect().top - busList.clientHeight / 2;
}

// 지도에 노선 선 + 정류소 점 그리기
function drawRouteOnMap() {
  if (!stationMap) return;
  clearLayer(routeLayer);
  const points = currentRoute.stops.filter(stop => stop.x && stop.y);
  if (!points.length) return;
  const lineColor = getComputedStyle(document.documentElement).getPropertyValue(`--route-${currentRoute.color}`).trim() || '#2f6bff';
  // 실제 도로 경로가 있으면 그 모양으로, 없으면 정류소를 직선으로 이음
  const path = (currentRoute.path?.length ? currentRoute.path : points.map(stop => [stop.y, stop.x])).map(([lat, lng]) => latLng(lat, lng));
  // 테두리(어두운 굵은 선) 위에 노선 색 선
  [{ strokeWeight: 9, strokeColor: '#000', strokeOpacity: 0.35 }, { strokeWeight: 5, strokeColor: lineColor, strokeOpacity: 0.95 }].forEach(style => {
    const line = new kakao.maps.Polyline({ path, ...style });
    line.setMap(stationMap);
    routeLayer.push(line);
  });
  points.forEach(stop => addOverlay(routeLayer, stop.y, stop.x, '', { className: 'route-dot', title: `${stop.seq}. ${stop.stationName}` })
    .getContent().style.setProperty('--route-color', lineColor));
  fitMap(points.map(stop => [stop.y, stop.x]), 30, 1);
}

// ----- 실시간 버스 위치 -----

// 노선도를 여는 동안 LIVE_BUS_SECONDS 마다 버스 위치를 새로 그림
function startLiveBuses() {
  stopLiveBuses();
  loadLiveBuses();
  liveBusTimer = setInterval(() => { if (!document.hidden) loadLiveBuses(); }, LIVE_BUS_SECONDS * 1000);
}

function stopLiveBuses() {
  clearInterval(liveBusTimer);
  liveBusTimer = null;
  if (liveBusLayer) clearLayer(liveBusLayer);
  liveBusLayer = null;
}

async function loadLiveBuses() {
  const route = currentRoute;
  if (!route?.stops) return;
  try {
    const buses = await fetchBusPositions(route);
    if (currentRoute !== route) return;   // 그사이 노선도를 닫았거나 바꿨으면 버림
    renderLiveBuses(buses);
  } catch (error) {
    if (currentRoute !== route) return;
    console.warn('버스 위치 불러오기 실패:', error);
    const chip = document.getElementById('routeLive');
    if (chip) { chip.className = 'route-live is-error'; chip.textContent = error.message; }
  }
}

// 버스 위치를 지도(버스 아이콘 + 번호판)와 정류소 목록(해당 정류소 옆 표시) 두 곳에 그림
function renderLiveBuses(buses) {
  const chip = document.getElementById('routeLive');
  const time = new Date().toLocaleTimeString('ko-KR', { hour: '2-digit', minute: '2-digit', second: '2-digit' });
  if (chip) {
    chip.className = 'route-live' + (buses.length ? ' is-live' : '');
    chip.innerHTML = buses.length ? `<i class="pulse-dot"></i>운행 중 ${buses.length}대 · ${time}` : `운행 중인 버스 없음 · ${time}`;
  }
  // 목록: 이전 표시 지우고 다시
  busList.querySelectorAll('.live-bus-chip').forEach(el => el.remove());
  busList.querySelectorAll('.route-stop.has-bus').forEach(el => el.classList.remove('has-bus'));
  buses.forEach(bus => {
    const li = busList.querySelector(`.route-stop-button[data-stop-seq="${bus.seq}"]`)?.closest('.route-stop');
    if (!li) return;
    li.classList.add('has-bus');
    const details = [bus.atStop ? '정차 중' : '이동 중', bus.lowFloor ? '저상' : '', bus.seats !== null ? `좌석 ${bus.seats}` : '', bus.crowded || ''].filter(Boolean).join(' · ');
    li.insertAdjacentHTML('beforeend', `<button type="button" class="live-bus-chip" data-lat="${bus.lat}" data-lng="${bus.lng}">${icon('bus')}<b>${escapeHtml(bus.plateNo.slice(-4) || '버스')}</b><small>${escapeHtml(details)}</small></button>`);
  });
  // 지도
  if (!stationMap) return;
  if (liveBusLayer) clearLayer(liveBusLayer);
  liveBusLayer = [];
  buses.forEach(bus => addOverlay(liveBusLayer, bus.lat, bus.lng, `<span>${icon('bus')}</span><b>${escapeHtml(bus.plateNo.slice(-4))}</b>`,
    { className: `live-bus-marker route-${currentRoute.color}`, title: `${bus.plateNo}${bus.crowded ? ' · ' + bus.crowded : ''}`, zIndex: 20 }));
}

// 노선도 닫기 (정류소를 바꾸거나 "도착정보로"를 누를 때)
function closeRoute() {
  if (!currentRoute) return;
  currentRoute = null;
  stopLiveBuses();
  clearLayer(routeLayer);
  if (lastArrivals) renderArrivals(lastArrivals, false);
  if (currentStation?.x && stationMap) moveMap(currentStation.y, currentStation.x, 3);
}

// 목록 칸 클릭: 노선도 열기 / 닫기 / 정류소로 지도 이동
function handleBusListClick(event) {
  const routeButton = event.target.closest('.route-map-button');
  if (routeButton) { showRoute(routeButton.dataset.routeId, routeButton.dataset.routeName, routeButton.dataset.routeColor, routeButton.dataset.routeCity); return; }
  if (event.target.closest('.route-back')) { closeRoute(); return; }
  const liveChip = event.target.closest('.live-bus-chip');
  if (liveChip && stationMap) { moveMap(Number(liveChip.dataset.lat), Number(liveChip.dataset.lng), 4); return; }
  const stopButton = event.target.closest('.route-stop-button');
  const stop = stopButton && currentRoute?.stops?.find(item => item.seq === Number(stopButton.dataset.stopSeq));
  if (stop?.x && stationMap) moveMap(stop.y, stop.x, 3);
}

// HTML이 모두 준비되면 시작
document.addEventListener('DOMContentLoaded', startBusApp);
