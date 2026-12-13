// =====================================================================
// 오늘의 날씨 - 동작 코드
// 구성: 1.설정 → 2.날씨코드 → 3.저장소 → 4.API → 5.상태 → 6.화면그리기
//       → 7.현재위치 → 8.장소선택/저장 → 9.알림 → 10.시작
// 새 기능을 넣을 때는 해당 번호 구역에 함수를 추가하면 됩니다.
// =====================================================================

// ===== 1. 설정값 (주소·횟수 등은 여기서만 바꾸면 됨) =====
const CONFIG = {
  forecastApiUrl: 'https://api.open-meteo.com/v1/forecast',                    // 날씨 예보 API (키 불필요)
  airQualityApiUrl: 'https://air-quality-api.open-meteo.com/v1/air-quality',   // 미세먼지 API (키 불필요)
  geocodingApiUrl: 'https://nominatim.openstreetmap.org/search',               // 장소·주소 검색 API (한글 검색 가능, 키 불필요)
  reverseGeocodingApiUrl: 'https://api.bigdatacloud.net/data/reverse-geocode-client', // 좌표 → 장소명 API (키 불필요)
  retryCount: 2,               // 요청 실패 시 자동으로 다시 시도할 횟수
  retryDelayMs: 1500,          // 다시 시도하기 전 기다리는 시간 (1.5초)
  hourlyForecastHours: 24,     // 시간대별 예보로 보여줄 시간 수
  alertCheckMinutes: 15,       // 알림 조건을 확인하는 주기 (분)
  locationChangeDegrees: 0.01, // 이만큼(약 1km) 이상 움직였을 때만 날씨를 다시 불러옴
  storageKeys: {               // 브라우저 저장소에 쓰는 이름
    savedPlaces: 'weather.savedPlaces',   // 관심 장소 목록
    alerts: 'weather.alerts',             // 알림 설정 목록
  },
};

// ===== 2. 날씨 코드 → 한글 설명과 아이콘 (WMO 국제 표준 코드) =====
const WEATHER_CODE_TABLE = {
  0: ['맑음', '☀️'], 1: ['대체로 맑음', '🌤️'], 2: ['구름 조금', '⛅'], 3: ['흐림', '☁️'],
  45: ['안개', '🌫️'], 48: ['짙은 안개', '🌫️'],
  51: ['약한 이슬비', '🌦️'], 53: ['이슬비', '🌦️'], 55: ['강한 이슬비', '🌧️'],
  61: ['약한 비', '🌦️'], 63: ['비', '🌧️'], 65: ['강한 비', '🌧️'],
  66: ['어는 비', '🌧️'], 67: ['강한 어는 비', '🌧️'],
  71: ['약한 눈', '🌨️'], 73: ['눈', '🌨️'], 75: ['강한 눈', '❄️'], 77: ['싸락눈', '🌨️'],
  80: ['소나기', '🌦️'], 81: ['강한 소나기', '🌧️'], 82: ['매우 강한 소나기', '⛈️'],
  85: ['눈 소나기', '🌨️'], 86: ['강한 눈 소나기', '❄️'],
  95: ['뇌우', '⛈️'], 96: ['우박 동반 뇌우', '⛈️'], 99: ['강한 우박 뇌우', '⛈️'],
};

// 날씨 코드를 받아 { 설명, 아이콘 }을 돌려줌
function getWeatherDescription(weatherCode) {
  const found = WEATHER_CODE_TABLE[weatherCode];          // 표에서 코드 찾기
  return found                                            // 찾았으면
    ? { text: found[0], icon: found[1] }                  //   설명과 아이콘 반환
    : { text: '정보 없음', icon: '❔' };                    // 없으면 '정보 없음'
}

// 날씨 코드와 낮/밤으로 화면 색 테마 이름을 정함 (CSS의 body[data-weather="..."]와 짝)
function getWeatherTheme(weatherCode, isDay) {
  if (isDay === 0) return 'night';                        // 밤이면 밤 테마
  if (weatherCode <= 1) return 'sunny';                   // 맑음
  if (weatherCode <= 48) return 'cloudy';                 // 구름·흐림·안개
  if (weatherCode >= 95) return 'storm';                  // 뇌우
  if ((weatherCode >= 71 && weatherCode <= 77) || weatherCode === 85 || weatherCode === 86) return 'snow';   // 눈
  return 'rain';                                          // 나머지는 비 종류
}

// ===== 3. 브라우저 저장소 (localStorage) =====

// 저장소에서 값을 읽어옴. 없거나 읽기 실패 시 기본값을 돌려줌
function loadFromStorage(storageKey, defaultValue) {
  try {                                                   // 사생활 보호 모드 등에서 실패할 수 있으므로 보호
    const savedText = localStorage.getItem(storageKey);   // 저장된 글자 읽기
    return savedText ? JSON.parse(savedText) : defaultValue;   // 있으면 객체로 바꿔 반환, 없으면 기본값
  } catch (error) {                                       // 실패하면
    return defaultValue;                                  //   기본값 반환
  }
}

// 저장소에 값을 저장함. 성공하면 true, 실패하면 false
function saveToStorage(storageKey, value) {
  try {                                                   // 용량 초과 등으로 실패할 수 있으므로 보호
    localStorage.setItem(storageKey, JSON.stringify(value));   // 객체를 글자로 바꿔 저장
    return true;                                          // 성공
  } catch (error) {                                       // 실패하면
    return false;                                         //   실패 알림
  }
}

// ===== 4. 외부 API 호출 =====

// 지정한 시간(ms)만큼 기다림
function waitMilliseconds(milliseconds) {
  return new Promise((resolve) => setTimeout(resolve, milliseconds));   // 시간이 지나면 끝나는 약속 반환
}

// 주소로 JSON 데이터를 받아옴. 실패하면 CONFIG.retryCount 만큼 자동 재시도
async function fetchJsonWithRetry(url) {
  for (let attempt = 0; attempt <= CONFIG.retryCount; attempt++) {   // 처음 1번 + 재시도 횟수만큼 반복
    try {                                                 // 네트워크 오류 대비
      const response = await fetch(url);                  // 서버에 요청
      if (!response.ok) throw new Error('서버 응답 오류 ' + response.status);   // 200번대가 아니면 오류
      return await response.json();                       // 성공하면 JSON으로 바꿔 반환
    } catch (error) {                                     // 실패하면
      if (attempt === CONFIG.retryCount) throw error;     //   마지막 시도였으면 오류를 넘김
      await waitMilliseconds(CONFIG.retryDelayMs);        //   아니면 잠깐 기다렸다가 다시 시도
    }
  }
}

// 좌표의 날씨(현재·시간별·날짜별)와 미세먼지를 함께 가져옴
async function fetchWeatherData(latitude, longitude) {
  const forecastParams = new URLSearchParams({            // 예보 API에 보낼 조건
    latitude, longitude,                                  // 위도, 경도
    current: 'temperature_2m,apparent_temperature,weather_code,relative_humidity_2m,wind_speed_10m,is_day', // 현재값 항목 (is_day: 낮이면 1, 밤이면 0)
    hourly: 'temperature_2m,weather_code,precipitation_probability',      // 시간별 항목
    daily: 'weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,uv_index_max', // 날짜별 항목
    timezone: 'auto',                                     // 그 장소의 현지 시간 기준
    forecast_days: 7,                                     // 7일 예보
  });
  const airParams = new URLSearchParams({                 // 미세먼지 API에 보낼 조건
    latitude, longitude,                                  // 위도, 경도
    current: 'pm10,pm2_5',                                // 미세먼지, 초미세먼지
  });
  const [forecast, airQuality] = await Promise.all([      // 두 요청을 동시에 보냄
    fetchJsonWithRetry(CONFIG.forecastApiUrl + '?' + forecastParams),       // 예보 (실패하면 전체 실패)
    fetchJsonWithRetry(CONFIG.airQualityApiUrl + '?' + airParams).catch(() => null), // 미세먼지 (실패해도 계속)
  ]);
  return { forecast, airQuality };                        // 두 결과를 묶어 반환
}

// 검색어로 장소 목록을 찾음
async function searchPlacesByName(searchWord) {
  const params = new URLSearchParams({                    // 검색 조건
    q: searchWord,                                        // 검색어 (장소명 또는 주소)
    limit: 10,                                            // 최대 10개
    'accept-language': 'ko',                              // 한국어 이름으로
    format: 'jsonv2',                                     // JSON 형식
  });
  const results = await fetchJsonWithRetry(CONFIG.geocodingApiUrl + '?' + params);   // 검색 요청
  return results.map((result) => ({                       // 결과를 앱에서 쓰는 장소 모양으로 변환
    id: String(result.place_id),                          // 고유 번호
    name: result.name || result.display_name.split(',')[0],   // 장소 이름 (없으면 주소 첫 부분)
    region: result.display_name,                          // 전체 주소 (예: 강남, 테헤란로, 역삼1동, 강남구, 서울특별시)
    latitude: Number(result.lat),                         // 위도 (글자 → 숫자)
    longitude: Number(result.lon),                        // 경도 (글자 → 숫자)
  }));
}

// 좌표로 장소명을 찾음. 실패하면 '현재 위치'라고 표시
async function findPlaceNameByCoordinates(latitude, longitude) {
  const params = new URLSearchParams({ latitude, longitude, localityLanguage: 'ko' });   // 요청 조건
  try {                                                   // 실패해도 날씨는 보여줘야 하므로 보호
    const data = await fetchJsonWithRetry(CONFIG.reverseGeocodingApiUrl + '?' + params); // 요청
    const name = [data.city, data.locality].filter(Boolean).join(' ');   // 시 + 동네 이름 붙이기
    return name || '현재 위치';                            // 이름이 없으면 '현재 위치'
  } catch (error) {                                       // 실패하면
    return '현재 위치';                                    //   '현재 위치'
  }
}

// ===== 5. 앱 상태 (화면에 보여줄 데이터를 한곳에 모아둠) =====
const appState = {
  currentPosition: null,       // 마지막으로 확인한 내 위치 { latitude, longitude }
  selectedPlace: null,         // 지금 화면에 보여주는 장소
  savedPlaces: loadFromStorage(CONFIG.storageKeys.savedPlaces, []),   // 관심 장소 목록
  alerts: loadFromStorage(CONFIG.storageKeys.alerts, []),             // 알림 설정 목록
};
const CURRENT_LOCATION_ID = 'current';   // '현재 위치'를 나타내는 특별한 장소 번호

// id로 화면 요소를 찾는 짧은 함수
function getElement(elementId) {
  return document.getElementById(elementId);              // HTML에서 해당 id 요소 반환
}

// ===== 6. 화면 그리기 =====

// 새 요소를 만들고 글자를 넣음 (textContent를 써서 외부 데이터가 HTML로 실행되지 않게 함)
function createElementWithText(tagName, text, className) {
  const element = document.createElement(tagName);        // 요소 만들기
  if (text !== undefined) element.textContent = text;     // 글자 넣기
  if (className) element.className = className;           // 클래스 지정
  return element;                                         // 완성된 요소 반환
}

// 로딩·오류·빈 안내·날씨 중 하나만 보이게 함 ('loading' | 'error' | 'empty' | 'weather')
function showWeatherPanelState(stateName, errorMessage) {
  getElement('loadingBox').hidden = stateName !== 'loading';      // 로딩 상자
  getElement('errorBox').hidden = stateName !== 'error';          // 오류 상자
  getElement('emptyBox').hidden = stateName !== 'empty';          // 빈 안내 상자
  getElement('weatherContent').hidden = stateName !== 'weather';  // 날씨 내용
  if (errorMessage) getElement('errorMessageText').textContent = errorMessage;   // 오류 문구 넣기
}

// 숫자를 반올림해서 단위를 붙임. 값이 없으면 '정보 없음'
function formatValue(value, unit) {
  return value === null || value === undefined            // 값이 비어 있으면
    ? '정보 없음'                                          //   '정보 없음'
    : Math.round(value) + unit;                           //   아니면 반올림 + 단위
}

// 체감온도가 실제 기온과 얼마나 다른지 쉬운 말로 설명
function describeFeelsLike(temperature, feelsLike) {
  const difference = feelsLike - temperature;             // 체감 - 실제
  if (difference <= -3) return '실제보다 춥게 느껴져요. 바람을 막는 옷을 챙기세요.';   // 3도 이상 낮음
  if (difference >= 3) return '실제보다 덥게 느껴져요. 물을 자주 마시세요.';          // 3도 이상 높음
  return '실제 기온과 비슷하게 느껴져요.';                    // 비슷함
}

// 자외선 지수를 쉬운 말로 설명
function describeUvIndex(uvIndex) {
  if (uvIndex < 3) return '낮음 - 걱정 없어요';                // 0~2
  if (uvIndex < 6) return '보통 - 오래 밖에 있으면 선크림을 바르세요';   // 3~5
  if (uvIndex < 8) return '높음 - 모자와 선크림이 필요해요';     // 6~7
  if (uvIndex < 11) return '매우 높음 - 한낮 외출을 줄이세요';    // 8~10
  return '위험 - 가능하면 실내에 있으세요';                     // 11 이상
}

// 미세먼지(PM10) 농도를 쉬운 말로 설명 (환경부 기준)
function describePm10(pm10) {
  if (pm10 <= 30) return '좋음';                            // 0~30
  if (pm10 <= 80) return '보통';                            // 31~80
  if (pm10 <= 150) return '나쁨 - 마스크를 권장해요';          // 81~150
  return '매우 나쁨 - 외출을 줄이세요';                         // 151 이상
}

// 초미세먼지(PM2.5) 농도를 쉬운 말로 설명 (환경부 기준)
function describePm25(pm25) {
  if (pm25 <= 15) return '좋음';                            // 0~15
  if (pm25 <= 35) return '보통';                            // 16~35
  if (pm25 <= 75) return '나쁨 - 마스크를 권장해요';           // 36~75
  return '매우 나쁨 - 외출을 줄이세요';                         // 76 이상
}

// 현재 날씨 카드 그리기
function renderCurrentWeather(place, forecast) {
  const current = forecast.current;                       // 현재 날씨 데이터
  const weather = getWeatherDescription(current.weather_code);   // 날씨 상태 설명
  document.body.dataset.weather = getWeatherTheme(current.weather_code, current.is_day);   // 날씨에 맞게 화면 색 바꾸기
  getElement('placeNameText').textContent = place.name;   // 장소 이름
  getElement('weatherIconText').textContent = weather.icon;      // 아이콘
  getElement('temperatureText').textContent = formatValue(current.temperature_2m, '°C');   // 기온
  getElement('weatherDescriptionText').textContent = weather.text;   // 상태 글자
  getElement('feelsLikeText').textContent = current.apparent_temperature === null   // 체감온도가 없으면
    ? '체감온도: 정보 없음'                                                          //   없음 안내
    : '체감온도 ' + formatValue(current.apparent_temperature, '°C') + ' · ' +       //   있으면 값과
      describeFeelsLike(current.temperature_2m, current.apparent_temperature);     //   설명
  getElement('extraInfoText').textContent =                                        // 추가 정보
    '습도 ' + formatValue(current.relative_humidity_2m, '%') +                      //   습도
    ' · 바람 ' + formatValue(current.wind_speed_10m, 'km/h');                       //   풍속
  getElement('updatedTimeText').textContent = '기준 시각 ' + current.time.replace('T', ' ');   // 갱신 시각
  const isSaved = appState.savedPlaces.some((saved) => saved.id === place.id);    // 이미 저장했는지
  getElement('savePlaceButton').hidden = place.id === CURRENT_LOCATION_ID || isSaved;   // 현재 위치나 저장된 곳이면 저장 버튼 숨김
}

// 건강 정보 카드 그리기
function renderHealthInfo(forecast, airQuality) {
  const list = getElement('healthInfoList');              // 목록 요소
  list.replaceChildren();                                 // 이전 내용 지우기
  const uvIndex = forecast.daily.uv_index_max?.[0];       // 오늘 최고 자외선 지수
  list.append(createElementWithText('li', uvIndex === null || uvIndex === undefined   // 자외선 항목
    ? '☀️ 자외선: 정보 없음'                                                         //   없을 때
    : '☀️ 자외선 ' + uvIndex.toFixed(1) + ' · ' + describeUvIndex(uvIndex)));       //   있을 때
  const pm10 = airQuality?.current?.pm10;                 // 미세먼지 값
  const pm25 = airQuality?.current?.pm2_5;                // 초미세먼지 값
  list.append(createElementWithText('li', pm10 === null || pm10 === undefined       // 미세먼지 항목
    ? '😷 미세먼지: 정보 없음'                                                       //   없을 때
    : '😷 미세먼지 ' + Math.round(pm10) + '㎍/㎥ · ' + describePm10(pm10)));        //   있을 때
  list.append(createElementWithText('li', pm25 === null || pm25 === undefined       // 초미세먼지 항목
    ? '😷 초미세먼지: 정보 없음'                                                     //   없을 때
    : '😷 초미세먼지 ' + Math.round(pm25) + '㎍/㎥ · ' + describePm25(pm25)));      //   있을 때
}

// 지금 시각에 해당하는 시간별 예보의 위치(번호)를 찾음
function findCurrentHourIndex(forecast) {
  const currentHour = forecast.current.time.slice(0, 13); // '2026-11-16T14' 처럼 시까지만 자르기
  const index = forecast.hourly.time.findIndex((time) => time >= currentHour);   // 지금 이후 첫 시간
  return Math.max(index, 0);                              // 못 찾으면 0번
}

// 시간대별 예보 그리기
function renderHourlyForecast(forecast) {
  const list = getElement('hourlyForecastList');          // 목록 요소
  list.replaceChildren();                                 // 이전 내용 지우기
  const startIndex = findCurrentHourIndex(forecast);      // 지금 시각부터 시작
  const hourly = forecast.hourly;                         // 시간별 데이터
  const times = hourly.time.slice(startIndex, startIndex + CONFIG.hourlyForecastHours);   // 24시간치만
  if (times.length === 0) {                               // 데이터가 없으면
    list.append(createElementWithText('li', '예보 데이터가 없거나 갱신이 지연되고 있어요.'));   // 안내
    return;                                               // 끝
  }
  times.forEach((time, offset) => {                       // 시간마다 칸 하나씩
    const index = startIndex + offset;                    // 원래 데이터의 번호
    const weather = getWeatherDescription(hourly.weather_code[index]);   // 날씨 설명
    const item = document.createElement('li');            // 칸 만들기
    item.append(                                          // 칸 안에 넣기
      createElementWithText('div', offset === 0 ? '지금' : Number(time.slice(11, 13)) + '시'),   // 시각
      createElementWithText('div', weather.icon),         // 아이콘
      createElementWithText('div', formatValue(hourly.temperature_2m[index], '°')),            // 기온
      createElementWithText('div', '💧' + formatValue(hourly.precipitation_probability[index], '%')),   // 강수확률
    );
    item.title = weather.text;                            // 마우스를 올리면 날씨 상태 표시
    list.append(item);                                    // 목록에 추가
  });
}

// 날짜별 예보 그리기
function renderDailyForecast(forecast) {
  const list = getElement('dailyForecastList');           // 목록 요소
  list.replaceChildren();                                 // 이전 내용 지우기
  const daily = forecast.daily;                           // 날짜별 데이터
  if (!daily.time || daily.time.length === 0) {           // 데이터가 없으면
    list.append(createElementWithText('li', '예보 데이터가 없거나 갱신이 지연되고 있어요.'));   // 안내
    return;                                               // 끝
  }
  const dayNames = ['일', '월', '화', '수', '목', '금', '토'];   // 요일 이름
  daily.time.forEach((date, index) => {                   // 날짜마다 한 줄씩
    const weather = getWeatherDescription(daily.weather_code[index]);   // 날씨 설명
    const dayOfWeek = dayNames[new Date(date + 'T00:00').getDay()];     // 요일 계산
    const item = document.createElement('li');            // 줄 만들기
    item.append(                                          // 줄 안에 넣기
      createElementWithText('span', index === 0 ? '오늘' : date.slice(5).replace('-', '/') + '(' + dayOfWeek + ')'),   // 날짜
      createElementWithText('span', weather.icon),        // 아이콘
      createElementWithText('span', weather.text + ' 💧' + formatValue(daily.precipitation_probability_max[index], '%')),   // 상태 + 강수확률
      createElementWithText('span', formatValue(daily.temperature_2m_min[index], '°') + ' / ' + formatValue(daily.temperature_2m_max[index], '°')),   // 최저/최고
    );
    list.append(item);                                    // 목록에 추가
  });
}

// 검색 결과 목록 그리기
function renderSearchResults(places) {
  const list = getElement('searchResultList');            // 목록 요소
  list.replaceChildren();                                 // 이전 결과 지우기
  places.forEach((place) => {                             // 장소마다 한 줄씩
    const item = document.createElement('li');            // 줄 만들기
    const selectButton = createElementWithText('button', place.name, 'place-select-button');   // 장소 이름 버튼
    selectButton.type = 'button';                         // 폼 제출 방지
    selectButton.append(createElementWithText('small', place.region));   // 지역 설명 추가
    selectButton.addEventListener('click', () => showWeatherForPlace(place));   // 누르면 날씨 보기
    const saveButton = createElementWithText('button', '⭐ 저장', 'secondary-button');   // 저장 버튼
    saveButton.type = 'button';                           // 폼 제출 방지
    saveButton.addEventListener('click', () => savePlace(place));   // 누르면 관심 장소에 저장
    item.append(selectButton, saveButton);                // 줄에 버튼들 넣기
    list.append(item);                                    // 목록에 추가
  });
}

// 관심 장소 목록 그리기
function renderSavedPlaces() {
  const list = getElement('savedPlaceList');              // 목록 요소
  list.replaceChildren();                                 // 이전 내용 지우기
  getElement('savedPlaceStatusText').textContent = appState.savedPlaces.length === 0   // 비어 있으면
    ? '저장한 장소가 없어요. 검색 후 ⭐ 저장을 눌러 주세요.'                            //   안내
    : '';                                                                            //   아니면 안내 없음
  appState.savedPlaces.forEach((place) => {               // 장소마다 한 줄씩
    const item = document.createElement('li');            // 줄 만들기
    const selectButton = createElementWithText('button', place.name, 'place-select-button');   // 이름 버튼
    selectButton.type = 'button';                         // 일반 버튼
    selectButton.append(createElementWithText('small', place.region));   // 지역 설명
    selectButton.addEventListener('click', () => showWeatherForPlace(place));   // 누르면 날씨 보기
    const renameButton = createElementWithText('button', '✏️', 'secondary-button');   // 이름 바꾸기 버튼
    renameButton.type = 'button';                         // 일반 버튼
    renameButton.setAttribute('aria-label', place.name + ' 이름 바꾸기');   // 스크린리더용 설명
    renameButton.addEventListener('click', () => renameSavedPlace(place.id));   // 누르면 이름 편집
    const deleteButton = createElementWithText('button', '🗑️', 'danger-button');   // 삭제 버튼
    deleteButton.type = 'button';                         // 일반 버튼
    deleteButton.setAttribute('aria-label', place.name + ' 삭제');   // 스크린리더용 설명
    deleteButton.addEventListener('click', () => deleteSavedPlace(place.id));   // 누르면 삭제
    item.append(selectButton, renameButton, deleteButton);   // 줄에 버튼들 넣기
    list.append(item);                                    // 목록에 추가
  });
  renderAlertPlaceOptions();                              // 알림 장소 선택지도 같이 갱신
}

// ===== 7. 현재 위치 =====
let locationWatchId = null;    // 위치 추적 번호 (중복 추적 방지용)

// 위치 상태 문구 표시
function showLocationStatus(message) {
  getElement('locationStatusText').textContent = message; // 문구 넣기
}

// 위치 추적 시작 (권한이 없으면 브라우저가 이때 권한을 물어봄)
function startLocationTracking() {
  if (!('geolocation' in navigator)) {                    // 브라우저가 위치 기능을 지원하지 않으면
    showLocationStatus('이 브라우저는 위치 기능을 지원하지 않아요. 장소 검색을 이용해 주세요.');   // 대체 방법 안내
    return;                                               // 끝
  }
  if (locationWatchId !== null) return;                   // 이미 추적 중이면 다시 시작하지 않음
  showLocationStatus('위치를 확인하는 중...');               // 진행 상태 표시
  if (!appState.selectedPlace) showWeatherPanelState('loading');   // 보고 있는 장소가 없으면 로딩 표시
  locationWatchId = navigator.geolocation.watchPosition(  // 위치가 바뀔 때마다 알려 달라고 등록
    handleLocationUpdate,                                 // 성공 시 실행할 함수
    handleLocationError,                                  // 실패 시 실행할 함수
    { enableHighAccuracy: false, timeout: 15000, maximumAge: 300000 },   // 정확도 보통, 15초 제한, 5분 이내 값 재사용
  );
}

// 새 위치를 받았을 때
function handleLocationUpdate(position) {
  const newPosition = {                                   // 필요한 값만 꺼냄
    latitude: position.coords.latitude,                   // 위도
    longitude: position.coords.longitude,                 // 경도
  };
  const previous = appState.currentPosition;              // 이전 위치
  const movedEnough = !previous ||                        // 처음이거나
    Math.abs(previous.latitude - newPosition.latitude) > CONFIG.locationChangeDegrees ||    // 위도가 충분히 바뀌었거나
    Math.abs(previous.longitude - newPosition.longitude) > CONFIG.locationChangeDegrees;   // 경도가 충분히 바뀌었으면
  if (!movedEnough) return;                               // 거의 그대로면 다시 불러오지 않음
  appState.currentPosition = newPosition;                 // 새 위치 저장
  showLocationStatus('✅ 위치 사용 중 (이동하면 자동으로 갱신돼요)');   // 상태 표시
  const isWatchingCurrent = !appState.selectedPlace || appState.selectedPlace.id === CURRENT_LOCATION_ID;   // 현재 위치를 보고 있는지
  if (isWatchingCurrent) showCurrentLocationWeather();    // 현재 위치를 보고 있을 때만 갱신
}

// 위치 확인에 실패했을 때 원인을 안내
function handleLocationError(error) {
  const messages = {                                      // 오류 번호별 안내 문구
    1: '위치 권한이 거부되었어요. 브라우저 주소창의 자물쇠 아이콘에서 권한을 허용하거나, 장소 검색을 이용해 주세요.',   // 권한 거부
    2: '위치를 확인할 수 없어요. 장소 검색이나 관심 장소를 이용해 주세요.',   // 위치 확인 불가
    3: '위치 확인 시간이 초과됐어요. 다시 시도하거나 장소 검색을 이용해 주세요.',   // 시간 초과
  };
  showLocationStatus('⚠️ ' + (messages[error.code] || messages[2]));   // 안내 표시
  if (error.code === 1 && locationWatchId !== null) {     // 권한 거부면
    navigator.geolocation.clearWatch(locationWatchId);    //   추적 중지
    locationWatchId = null;                               //   번호 초기화 (다시 누를 수 있게)
  }
  if (!appState.selectedPlace) showWeatherPanelState('empty');   // 보고 있는 장소가 없으면 검색 안내
  getElement('placeSearchInput').focus();                 // 바로 검색할 수 있게 입력칸으로 이동
}

// 현재 위치의 날씨 보여주기
async function showCurrentLocationWeather() {
  const position = appState.currentPosition;              // 저장된 내 위치
  if (!position) return startLocationTracking();          // 위치가 없으면 먼저 위치 확인
  const placeName = await findPlaceNameByCoordinates(position.latitude, position.longitude);   // 장소명 찾기
  showWeatherForPlace({                                   // 날씨 보여주기
    id: CURRENT_LOCATION_ID,                              // '현재 위치' 표시용 번호
    name: '📍 ' + placeName,                              // 장소명
    latitude: position.latitude,                          // 위도
    longitude: position.longitude,                        // 경도
  });
}

// 페이지를 열 때 위치 권한이 이미 허용돼 있으면 자동으로 시작
async function startLocationIfAlreadyAllowed() {
  if (!navigator.permissions) return;                     // 권한 조회 기능이 없는 브라우저면 버튼을 기다림
  try {                                                   // 일부 브라우저에서 실패할 수 있음
    const permission = await navigator.permissions.query({ name: 'geolocation' });   // 위치 권한 상태 조회
    if (permission.state === 'granted') startLocationTracking();   // 허용됨 → 자동 시작
    if (permission.state === 'denied') handleLocationError({ code: 1 });   // 거부됨 → 대체 방법 안내
  } catch (error) {                                       // 조회 실패 시
    // 아무것도 하지 않음: 사용자가 버튼을 눌러 시작할 수 있음
  }
}

// ===== 8. 장소 선택·저장·편집·삭제 =====
let lastRequestedPlace = null;    // '다시 시도' 버튼이 다시 불러올 장소

// 선택한 장소의 날씨를 불러와 화면에 보여줌
async function showWeatherForPlace(place) {
  lastRequestedPlace = place;                             // 재시도를 위해 기억
  showWeatherPanelState('loading');                       // 로딩 표시
  try {                                                   // 실패 대비
    const { forecast, airQuality } = await fetchWeatherData(place.latitude, place.longitude);   // 날씨 가져오기
    if (lastRequestedPlace !== place) return;             // 그 사이 다른 장소를 골랐으면 이 결과는 버림
    appState.selectedPlace = place;                       // 지금 보는 장소로 기록
    renderCurrentWeather(place, forecast);                // 현재 날씨 그리기
    renderHealthInfo(forecast, airQuality);               // 건강 정보 그리기
    renderHourlyForecast(forecast);                       // 시간대별 예보 그리기
    renderDailyForecast(forecast);                        // 날짜별 예보 그리기
    showWeatherPanelState('weather');                     // 날씨 화면 보이기
  } catch (error) {                                       // 자동 재시도까지 모두 실패하면
    if (lastRequestedPlace !== place) return;             // 다른 장소를 골랐으면 무시
    showWeatherPanelState('error', '날씨 정보를 잠시 불러올 수 없어요. 인터넷 연결을 확인한 뒤 다시 시도해 주세요.');   // 오류 + 재시도 안내
  }
}

// 관심 장소 목록을 저장소에 저장하고 화면을 갱신. 실패하면 false
function persistSavedPlaces(failMessage) {
  const success = saveToStorage(CONFIG.storageKeys.savedPlaces, appState.savedPlaces);   // 저장 시도
  renderSavedPlaces();                                    // 목록 다시 그리기
  if (!success) getElement('savedPlaceStatusText').textContent = '⚠️ ' + failMessage;   // 실패 안내
  return success;                                         // 결과 반환
}

// 장소를 관심 장소에 저장
function savePlace(place) {
  if (appState.savedPlaces.some((saved) => saved.id === place.id)) {   // 이미 저장된 장소면
    getElement('savedPlaceStatusText').textContent = '이미 저장된 장소예요.';   // 안내
    return;                                               // 끝
  }
  const placeToSave = { id: place.id, name: place.name, region: place.region || '', latitude: place.latitude, longitude: place.longitude };   // 필요한 값만 복사
  appState.savedPlaces.push(placeToSave);                 // 목록에 추가
  if (!persistSavedPlaces('저장에 실패했어요. 다시 시도해 주세요.')) {   // 저장 실패 시
    appState.savedPlaces.pop();                           //   방금 추가한 것 되돌리기
    renderSavedPlaces();                                  //   화면도 되돌리기
    getElement('savedPlaceStatusText').textContent = '⚠️ 저장에 실패했어요. 다시 시도해 주세요.';   // 실패 안내 유지
    return;                                               //   끝
  }
  if (appState.selectedPlace?.id === place.id) getElement('savePlaceButton').hidden = true;   // 보고 있는 장소면 저장 버튼 숨김
}

// 관심 장소 이름 바꾸기
function renameSavedPlace(placeId) {
  const place = appState.savedPlaces.find((saved) => saved.id === placeId);   // 해당 장소 찾기
  if (!place) return;                                     // 없으면 끝
  const newName = prompt('새 이름을 입력하세요', place.name);   // 새 이름 입력 받기
  if (!newName || !newName.trim()) return;                // 취소하거나 비어 있으면 끝
  const oldName = place.name;                             // 실패 시 되돌릴 이전 이름
  place.name = newName.trim();                            // 이름 바꾸기
  if (!persistSavedPlaces('이름 변경에 실패했어요. 다시 시도해 주세요.')) {   // 저장 실패 시
    place.name = oldName;                                 //   이전 이름으로 되돌리기
    renderSavedPlaces();                                  //   화면 되돌리기
    return;                                               //   끝
  }
  renderAlertList();                                      // 알림 목록의 장소 이름도 갱신
  if (appState.selectedPlace?.id === placeId) getElement('placeNameText').textContent = place.name;   // 보고 있는 장소면 제목도 갱신
}

// 관심 장소 삭제 (해당 장소의 알림도 함께 삭제)
function deleteSavedPlace(placeId) {
  const place = appState.savedPlaces.find((saved) => saved.id === placeId);   // 해당 장소 찾기
  if (!place) return;                                     // 없으면 끝
  if (!confirm('"' + place.name + '"을(를) 관심 장소에서 삭제할까요?\n이 장소의 알림도 함께 삭제됩니다.')) return;   // 삭제 확인
  const previousPlaces = appState.savedPlaces;            // 실패 시 되돌릴 이전 목록
  appState.savedPlaces = previousPlaces.filter((saved) => saved.id !== placeId);   // 목록에서 빼기
  if (!persistSavedPlaces('삭제에 실패했어요. 다시 시도해 주세요.')) {   // 저장 실패 시
    appState.savedPlaces = previousPlaces;                //   목록 되돌리기 (장소 유지)
    renderSavedPlaces();                                  //   화면 되돌리기
    getElement('savedPlaceStatusText').textContent = '⚠️ 삭제에 실패했어요. 다시 시도해 주세요.';   // 실패 안내
    return;                                               //   끝
  }
  appState.alerts = appState.alerts.filter((alert) => alert.placeId !== placeId);   // 이 장소의 알림 삭제
  persistAlerts();                                        // 알림 저장
  if (appState.selectedPlace?.id === placeId) getElement('savePlaceButton').hidden = false;   // 보고 있던 곳이면 저장 버튼 다시 보이기
}

// 장소 검색 폼을 제출했을 때
async function handlePlaceSearch(event) {
  event.preventDefault();                                 // 페이지 새로고침 막기
  const searchWord = getElement('placeSearchInput').value.trim();   // 검색어 (앞뒤 공백 제거)
  const statusText = getElement('searchStatusText');      // 상태 문구 요소
  if (!searchWord) return;                                // 검색어가 없으면 끝
  statusText.textContent = '검색 중...';                   // 진행 상태
  renderSearchResults([]);                                // 이전 결과 지우기
  try {                                                   // 실패 대비
    const places = await searchPlacesByName(searchWord);  // 검색
    statusText.textContent = places.length === 0          // 결과가 없으면
      ? '검색 결과가 없어요. 다른 이름으로 다시 검색해 주세요.'   //   재검색 안내
      : places.length + '개의 장소를 찾았어요.';               //   있으면 개수
    renderSearchResults(places);                          // 결과 그리기
  } catch (error) {                                       // 실패하면
    statusText.textContent = '⚠️ 검색에 실패했어요. 잠시 후 다시 검색해 주세요.';   // 재검색 안내
  }
}

// ===== 9. 날씨 알림 =====
const ALERT_TYPE_LABELS = {                               // 알림 조건별 설명 문구
  rain: (value) => '강수확률 ' + value + '% 이상',          // 비
  tempHigh: (value) => '기온 ' + value + '°C 이상',         // 더위
  tempLow: (value) => '기온 ' + value + '°C 이하',          // 추위
};
// 새 조건을 추가하려면: 위 표에 설명을 넣고, 아래 isAlertConditionMet에 판단 방법을 넣고, HTML select에 option을 추가

// 알림 대상 장소의 이름 찾기
function getAlertPlaceName(placeId) {
  if (placeId === CURRENT_LOCATION_ID) return '📍 현재 위치';   // 현재 위치
  const place = appState.savedPlaces.find((saved) => saved.id === placeId);   // 관심 장소에서 찾기
  return place ? place.name : '알 수 없는 장소';              // 이름 반환
}

// 알림 설정을 저장소에 저장하고 화면 갱신
function persistAlerts() {
  const success = saveToStorage(CONFIG.storageKeys.alerts, appState.alerts);   // 저장 시도
  renderAlertList();                                      // 목록 다시 그리기
  if (!success) getElement('alertStatusText').textContent = '⚠️ 알림 설정 저장에 실패했어요. 다시 시도해 주세요.';   // 실패 안내
  return success;                                         // 결과 반환
}

// 알림 장소 선택 상자 채우기 (현재 위치 + 관심 장소)
function renderAlertPlaceOptions() {
  const select = getElement('alertPlaceSelect');          // 선택 상자
  const previousValue = select.value;                     // 원래 선택값 기억
  select.replaceChildren();                               // 옵션 비우기
  select.append(new Option('📍 현재 위치', CURRENT_LOCATION_ID));   // 현재 위치 옵션
  appState.savedPlaces.forEach((place) => select.append(new Option(place.name, place.id)));   // 관심 장소 옵션들
  if ([...select.options].some((option) => option.value === previousValue)) select.value = previousValue;   // 원래 선택 복원
}

// 등록된 알림 목록 그리기
function renderAlertList() {
  const list = getElement('alertList');                   // 목록 요소
  list.replaceChildren();                                 // 이전 내용 지우기
  appState.alerts.forEach((alert) => {                    // 알림마다 한 줄씩
    const item = document.createElement('li');            // 줄 만들기
    const toggle = document.createElement('input');       // 켜기/끄기 체크박스
    toggle.type = 'checkbox';                             // 체크박스 형식
    toggle.checked = alert.enabled;                       // 현재 켜짐 상태
    const description = getAlertPlaceName(alert.placeId) + ' · ' + ALERT_TYPE_LABELS[alert.type](alert.value);   // 설명 글
    toggle.setAttribute('aria-label', description + ' 알림 켜기');   // 스크린리더용 설명
    toggle.addEventListener('change', () => toggleAlert(alert.id, toggle.checked));   // 바꾸면 반영
    const deleteButton = createElementWithText('button', '🗑️', 'danger-button');   // 삭제 버튼
    deleteButton.type = 'button';                         // 일반 버튼
    deleteButton.setAttribute('aria-label', description + ' 알림 삭제');   // 스크린리더용 설명
    deleteButton.addEventListener('click', () => deleteAlert(alert.id));   // 누르면 삭제
    item.append(toggle, createElementWithText('span', description), deleteButton);   // 줄 구성
    list.append(item);                                    // 목록에 추가
  });
}

// 새 알림 추가 폼을 제출했을 때
function handleAlertFormSubmit(event) {
  event.preventDefault();                                 // 페이지 새로고침 막기
  const value = Number(getElement('alertValueInput').value);   // 기준값을 숫자로
  if (!Number.isFinite(value)) return;                    // 숫자가 아니면 무시
  appState.alerts.push({                                  // 알림 추가
    id: String(Date.now()),                               // 고유 번호 (현재 시각)
    placeId: getElement('alertPlaceSelect').value,        // 대상 장소
    type: getElement('alertTypeSelect').value,            // 조건 종류
    value,                                                // 기준값
    enabled: true,                                        // 추가하면 바로 켜짐
    alreadyNotified: false,                               // 아직 알림 안 보냄
  });
  if (!persistAlerts()) appState.alerts.pop();            // 저장 실패 시 되돌리기
  showNotificationPermissionStatus();                     // 권한이 없으면 허용 방법 안내
  checkAllAlerts();                                       // 바로 한 번 확인
}

// 알림 켜기/끄기
function toggleAlert(alertId, enabled) {
  const alert = appState.alerts.find((item) => item.id === alertId);   // 해당 알림 찾기
  if (!alert) return;                                     // 없으면 끝
  alert.enabled = enabled;                                // 상태 바꾸기
  alert.alreadyNotified = false;                          // 다시 켜면 처음부터 확인
  if (!persistAlerts()) alert.enabled = !enabled;         // 저장 실패 시 되돌리기
}

// 알림 삭제
function deleteAlert(alertId) {
  const previousAlerts = appState.alerts;                 // 실패 시 되돌릴 이전 목록
  appState.alerts = previousAlerts.filter((item) => item.id !== alertId);   // 목록에서 빼기
  if (!persistAlerts()) {                                 // 저장 실패 시
    appState.alerts = previousAlerts;                     //   되돌리기
    renderAlertList();                                    //   화면 되돌리기
  }
}

// 알림 권한 상태를 확인해서 안내 문구 표시
function showNotificationPermissionStatus() {
  const statusText = getElement('alertStatusText');       // 상태 문구 요소
  const permissionButton = getElement('requestNotificationButton');   // 권한 요청 버튼
  if (!('Notification' in window)) {                      // 브라우저가 알림을 지원하지 않으면
    statusText.textContent = '이 브라우저는 알림을 지원하지 않아요. 설정은 저장되지만 알림은 받을 수 없어요.';   // 제한 사항 안내
    permissionButton.hidden = true;                       // 버튼 숨김
    return;                                               // 끝
  }
  const messages = {                                      // 권한 상태별 안내
    granted: '',                                          // 허용됨 → 안내 없음
    default: '알림을 받으려면 "알림 권한 허용하기"를 눌러 주세요. 날씨 조건을 만족할 때만 알림을 보냅니다.',   // 아직 안 물어봄 → 목적 안내
    denied: '⚠️ 알림 권한이 거부되어 있어요. 주소창의 자물쇠 아이콘 → 알림 → 허용으로 바꿔 주세요.',   // 거부됨 → 허용 방법 안내
  };
  statusText.textContent = messages[Notification.permission];   // 안내 표시
  permissionButton.hidden = Notification.permission !== 'default';   // 아직 안 물어봤을 때만 버튼 표시
}

// 알림 권한 요청 버튼을 눌렀을 때
async function requestNotificationPermission() {
  await Notification.requestPermission();                 // 브라우저에 권한 요청
  showNotificationPermissionStatus();                     // 결과에 맞게 안내 갱신
}

// 날씨 데이터가 알림 조건을 만족하는지 판단
function isAlertConditionMet(alert, forecast) {
  const hourIndex = findCurrentHourIndex(forecast);       // 지금 시각 번호
  if (alert.type === 'rain') return forecast.hourly.precipitation_probability[hourIndex] >= alert.value;   // 강수확률 이상
  if (alert.type === 'tempHigh') return forecast.current.temperature_2m >= alert.value;   // 기온 이상
  if (alert.type === 'tempLow') return forecast.current.temperature_2m <= alert.value;    // 기온 이하
  return false;                                           // 모르는 조건은 만족 안 함
}

// 브라우저 알림 보내기. 성공하면 true
function sendBrowserNotification(title, message) {
  if (!('Notification' in window) || Notification.permission !== 'granted') return false;   // 권한 없으면 실패
  try {                                                   // 일부 모바일 브라우저는 여기서 오류가 남
    new Notification(title, { body: message });           // 알림 띄우기
    return true;                                          // 성공
  } catch (error) {                                       // 실패하면
    getElement('alertStatusText').textContent = '⚠️ 알림 전송에 실패했어요. 다음 확인 때 다시 보낼게요. 계속 실패하면 브라우저 알림 설정을 확인해 주세요.';   // 재설정 안내
    return false;                                         // 실패
  }
}

// 켜져 있는 모든 알림의 조건을 확인
// shortcut: 페이지가 열려 있을 때만 확인함, 창을 닫아도 알림이 필요하면 서버 + Web Push로 바꿀 것
async function checkAllAlerts() {
  const enabledAlerts = appState.alerts.filter((alert) => alert.enabled);   // 켜진 알림만
  let changed = false;                                    // 저장할 변경이 있는지
  for (const alert of enabledAlerts) {                    // 하나씩 확인
    const place = alert.placeId === CURRENT_LOCATION_ID   // 현재 위치 알림이면
      ? appState.currentPosition                          //   확인 시점의 내 위치
      : appState.savedPlaces.find((saved) => saved.id === alert.placeId);   //   아니면 관심 장소
    if (!place) continue;                                 // 위치를 모르면 다음 확인 때 다시
    try {                                                 // 날씨를 못 받아도 다음 알림은 계속 확인
      const { forecast } = await fetchWeatherData(place.latitude, place.longitude);   // 날씨 가져오기
      const conditionMet = isAlertConditionMet(alert, forecast);   // 조건 확인
      if (conditionMet && !alert.alreadyNotified) {       // 처음 만족했을 때만
        const description = getAlertPlaceName(alert.placeId) + ' · ' + ALERT_TYPE_LABELS[alert.type](alert.value);   // 알림 내용
        alert.alreadyNotified = sendBrowserNotification('🔔 날씨 알림', description);   // 보내고 성공 여부 기록 (실패하면 다음에 재시도)
        changed = true;                                   // 변경 있음
      } else if (!conditionMet && alert.alreadyNotified) {   // 조건이 풀리면
        alert.alreadyNotified = false;                    // 다음에 다시 만족하면 또 알림
        changed = true;                                   // 변경 있음
      }
    } catch (error) {                                     // 날씨를 못 받으면
      // 다음 주기에 다시 확인함
    }
  }
  if (changed) persistAlerts();                           // 바뀐 게 있으면 저장
}

// ===== 10. 시작 =====

// 버튼·폼에 동작 연결
function connectEventHandlers() {
  getElement('useCurrentLocationButton').addEventListener('click', () => {   // 현재 위치 버튼
    appState.selectedPlace = null;                        // 현재 위치를 보겠다고 표시
    if (appState.currentPosition) showCurrentLocationWeather();   // 위치를 알면 바로 표시
    else startLocationTracking();                         // 모르면 위치 확인 시작
  });
  getElement('placeSearchForm').addEventListener('submit', handlePlaceSearch);   // 검색 폼
  getElement('retryButton').addEventListener('click', () => {   // 다시 시도 버튼
    if (lastRequestedPlace) showWeatherForPlace(lastRequestedPlace);   // 마지막 장소 다시 불러오기
  });
  getElement('savePlaceButton').addEventListener('click', () => {   // 날씨 카드의 저장 버튼
    if (appState.selectedPlace) savePlace(appState.selectedPlace);  // 보고 있는 장소 저장
  });
  getElement('alertForm').addEventListener('submit', handleAlertFormSubmit);   // 알림 추가 폼
  getElement('requestNotificationButton').addEventListener('click', requestNotificationPermission);   // 알림 권한 버튼
}

// 앱 시작
function startApp() {
  connectEventHandlers();                                 // 동작 연결
  renderSavedPlaces();                                    // 관심 장소 그리기 (알림 장소 선택지 포함)
  renderAlertList();                                      // 알림 목록 그리기
  showNotificationPermissionStatus();                     // 알림 권한 안내
  startLocationIfAlreadyAllowed();                        // 위치 권한이 이미 있으면 자동 시작
  checkAllAlerts();                                       // 열자마자 한 번 확인
  setInterval(checkAllAlerts,CONFIG.alertCheckMinutes * 60 * 1000);   // 정해진 주기마다 알림 확인
}

startApp();                                               // 실행!
