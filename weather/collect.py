"""기상청(단기예보)과 에어코리아(측정소 실시간) 값을 모아 지역마다 작은 파일 하나로 만든다.
열쇠와 요청 주소는 절대 찍지 않는다. 받지 못한 값은 지난번 것을 그대로 두고, 앱이 시각을 보고 오래된 값을 버린다."""
import collections, datetime as D, http.client, json, math, os, sys, threading, time, urllib.error, urllib.parse
from concurrent.futures import ThreadPoolExecutor
HERE = os.path.dirname(os.path.abspath(__file__))
OUT, OLD = sys.argv[1], sys.argv[2]
raw = os.environ['DATA_KEY'].strip(); KEY = urllib.parse.unquote(raw) if '%' in raw else raw
KST = D.timezone(D.timedelta(hours=9)); NOW = D.datetime.now(KST)
KMA = 'https://apis.data.go.kr/1360000/VilageFcstInfoService_2.0/'
AIR = 'https://apis.data.go.kr/B552584/ArpltnInforInqireSvc/getCtprvnRltmMesureDnsty'
stat = collections.Counter(); took = collections.defaultdict(list); START = time.time(); LIMIT = 150   # 초. 넘으면 더 묻지 않고 지난 값을 쓴다

HOLD = threading.local()
def fetch(url, wait=8):
    """연결을 끊지 않고 이어서 묻는다. 새 연결을 자주 만들면 정부 쪽 서버가 끊어 버린다."""
    u = urllib.parse.urlsplit(url); c = getattr(HOLD, 'c', {}).get(u.netloc)
    if c is None:
        c = http.client.HTTPSConnection(u.netloc, timeout=wait); HOLD.c = dict(getattr(HOLD, 'c', {}), **{u.netloc: c}); stat['연결'] += 1
    try:
        c.request('GET', u.path + '?' + u.query, headers={'User-Agent': 'weather-widget', 'Accept': 'application/json', 'Connection': 'keep-alive'}); r = c.getresponse(); b = r.read()
        if r.status != 200: raise urllib.error.HTTPError('', r.status, '', None, None)
        return json.loads(b.decode('utf-8'))
    except urllib.error.HTTPError: raise
    except Exception: c.close(); HOLD.c.pop(u.netloc, None); raise

def call(tag, url, q, key=True, tries=3, wait=8):
    for i in range(tries):
        if key and time.time() - START > LIMIT: stat[tag + ' 시간초과로 건너뜀'] += 1; return None
        t0 = time.time()
        try:
            u = url + '?' + urllib.parse.urlencode(dict(q, serviceKey=KEY) if key else q)
            j = fetch(u, wait)
            if not key: stat[tag + ' 됨'] += 1; return j
            c = j['response']['header']['resultCode']
            if c == '03': stat[tag + ' 자료없음'] += 1; return None
            if c == '00': stat[tag + ' 됨'] += 1; return j['response']['body']['items']
            stat[f'{tag} 코드{c}'] += 1
        except urllib.error.HTTPError as e: stat[f'{tag} HTTP{e.code}'] += 1
        except Exception as e: stat[f'{tag} {type(e).__name__}'] += 1
        finally: took[tag].append(time.time() - t0)
        time.sleep(.7 * (i + 1))
    return None

def kma(tag, op, t, p, rows=1500):
    r = call(tag, KMA + op, dict(dataType='JSON', numOfRows=rows, pageNo=1, base_date=t.strftime('%Y%m%d'), base_time=t.strftime('%H%M'), nx=p['x'], ny=p['y']))
    return r['item'] if r else None

def ok(v, lo, hi):
    try: v = float(v)
    except (TypeError, ValueError): return None
    return v if lo <= v <= hi else None

def daytime(la, lo, t):
    """해가 떠 있는가 (해 높이 -0.8도 위)"""
    n = t.timetuple().tm_yday; h = t.hour + t.minute / 60; b = 2 * math.pi * (n - 81) / 364
    dec = math.radians(23.45 * math.sin(b)); eq = 9.87 * math.sin(2 * b) - 7.53 * math.cos(b) - 1.5 * math.sin(b)
    ha = math.radians(15 * (h + (4 * (lo - 135) + eq) / 60 - 12)); a = math.radians(la)
    return math.degrees(math.asin(math.sin(a) * math.sin(dec) + math.cos(a) * math.cos(dec) * math.cos(ha))) > -.8

RAIN = {1: 61, 2: 68, 3: 71, 4: 80, 5: 51, 6: 68, 7: 71}   # 비, 비/눈, 눈, 소나기, 빗방울, 빗방울눈날림, 눈날림
SKY = {1: 0, 3: 2, 4: 3}                                    # 맑음, 구름많음, 흐림

def city(k, p, old):
    la, lo = map(float, k.split('_')); o = {'n': p['n'], 'd': p['d']}
    # 지금: 기온과 비·눈은 초단기실황(정시 관측), 하늘은 초단기예보
    cur = old.get('current'); hour = NOW.replace(minute=0, second=0, microsecond=0)
    if not cur or cur.get('at') != int(hour.timestamp() * 1000):
        for t in (hour, hour - D.timedelta(hours=1)):
            if cur and cur.get('at', 0) >= t.timestamp() * 1000: break
            it = kma('실황', 'getUltraSrtNcst', t, p)
            v = {x['category']: x['obsrValue'] for x in it or []}; temp = ok(v.get('T1H'), -50, 50)
            if temp is not None: cur = {'at': int(t.timestamp() * 1000), 'temperature_2m': temp, 'pty': int(ok(v.get('PTY'), 0, 7) or 0)}; break
    f = NOW - D.timedelta(minutes=46); f = f.replace(minute=30) if f.minute >= 30 else (f - D.timedelta(hours=1)).replace(minute=30)
    it = kma('초단기', 'getUltraSrtFcst', f, p); fc = {}
    for x in it or []: fc.setdefault(x['fcstDate'] + x['fcstTime'], {})[x['category']] = x['fcstValue']
    s = fc.get(NOW.strftime('%Y%m%d%H00')) or (fc[min(fc)] if fc else None)
    if cur:
        if s: cur['sky'] = int(ok(s.get('SKY'), 1, 4) or 1); cur['lgt'] = (ok(s.get('LGT'), 0, 999) or 0) > 0
        cur['weather_code'] = 95 if cur.get('lgt') and cur['pty'] else RAIN[cur['pty']] if cur['pty'] else SKY.get(cur.get('sky'), 0)
        cur['is_day'] = int(daytime(la, lo, NOW)); o['current'] = cur
    # 며칠 예보: 02시부터 3시간마다 새로 나온다
    b = NOW - D.timedelta(minutes=12); b = (b - D.timedelta(hours=(b.hour - 2) % 3)).replace(minute=0, second=0, microsecond=0)
    today = NOW.strftime('%Y-%m-%d'); days = {x['time']: x for x in old.get('days', []) if x['time'] >= today}; base = old.get('base')
    runs = [] if base == b.isoformat() else [b]
    two = NOW.replace(hour=2, minute=0, second=0, microsecond=0)
    if NOW >= two + D.timedelta(minutes=12) and b != two and not days.get(today, {}).get('full'): runs.insert(0, two)   # 오늘 최저·최고는 02시 발표에만 다 들어 있다
    for t in runs:
        it = kma('단기', 'getVilageFcst', t, p); by = {}
        for x in it or []: by.setdefault(x['fcstDate'], []).append(x)
        for d, l in by.items():
            g = lambda c, lo_, hi_: [v for v in (ok(x['fcstValue'], lo_, hi_) for x in l if x['category'] == c) if v is not None]
            n = f'{d[:4]}-{d[4:6]}-{d[6:]}'; T = g('TMP', -50, 50); mn, mx = g('TMN', -50, 50), g('TMX', -50, 50); e = dict(days.get(n, {'time': n}))
            if len(T) < 20 and not (mn and mx) and 'min' not in e: continue   # 하루가 다 차지 않은 마지막 날은 버린다
            if mn or 'min' not in e: e['min'] = min(mn or T)
            if mx or 'max' not in e: e['max'] = max(mx or T)
            if mn and mx: e['full'] = 1
            day = [x for x in l if '0600' <= x['fcstTime'] <= '2100']
            if day:
                R = [int(v) for v in (ok(x['fcstValue'], 0, 7) for x in day if x['category'] == 'PTY') if v]; K = [int(v) for v in (ok(x['fcstValue'], 1, 4) for x in day if x['category'] == 'SKY') if v]
                if R or K: e['code'] = RAIN[collections.Counter(R).most_common(1)[0][0]] if R else SKY.get(collections.Counter(K).most_common(1)[0][0], 0)
            P = g('POP', 0, 100)
            if P: e['pop'] = max(P)
            days[n] = e
        if it: base = max(base or '', t.isoformat())
    # 실제 기온이 예보한 최저·최고를 넘으면 실제 값에 맞춘다
    if cur and today in days and 'min' in days[today] and D.datetime.fromtimestamp(cur['at'] / 1000, KST).strftime('%Y-%m-%d') == today:
        e = days[today] = dict(days[today]); e['min'] = min(e['min'], cur['temperature_2m']); e['max'] = max(e['max'], cur['temperature_2m'])
    if base: o['base'] = base
    o['days'] = [days[n] for n in sorted(days) if all(q in days[n] for q in ('min', 'max', 'code', 'pop'))]
    return k, o

def main():
    P = json.load(open(os.path.join(HERE, 'places.json'), encoding='utf-8')); old = {}
    for k in P:
        try: old[k] = json.load(open(os.path.join(OLD, k + '.json'), encoding='utf-8'))
        except (OSError, ValueError): old[k] = {}
    # 에어코리아는 전국 값을 주는 데 7초 넘게 걸릴 때가 많아 넉넉히 기다린다. 그동안 기상청 값을 받는다
    side = ThreadPoolExecutor(1); air = side.submit(call, '미세먼지', AIR, dict(returnType='json', numOfRows=1000, pageNo=1, sidoName='전국', ver='1.3'), True, 3, 45)
    with ThreadPoolExecutor(int(os.environ.get('N', 4))) as ex: R = dict(ex.map(lambda k: city(k, P[k], old[k]), P))
    body = air.result(); st = {}
    for x in body or []:
        a, b = ok(x.get('pm10Value'), 0, 3000), ok(x.get('pm25Value'), 0, 2000)
        if (a is None and b is None) or not x.get('dataTime'): continue
        d, h = x['dataTime'].split(' ')   # 자정은 24:00 으로 온다
        t = D.datetime.strptime(d, '%Y-%m-%d').replace(tzinfo=KST) + D.timedelta(hours=int(h[:2]))
        st[x['stationName']] = [a, b, int(t.timestamp() * 1000)]
    # 기상청 단기예보가 닿지 않는 닷새 뒤부터만 Open-Meteo 로 채운다
    ks = list(P); far = call('먼날', 'https://api.open-meteo.com/v1/forecast', {'latitude': ','.join(k.split('_')[0] for k in ks), 'longitude': ','.join(k.split('_')[1] for k in ks),
        'daily': 'weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max', 'timezone': 'Asia/Seoul', 'forecast_days': 8}, key=False)
    os.makedirs(OUT, exist_ok=True); fresh = 0
    for i, k in enumerate(ks):
        o = R[k]; o['made'] = int(NOW.timestamp() * 1000); prev = old[k].get('air', {})
        o['air'] = {n: st.get(n) or prev[n] for n in P[k]['s'] if n in st or n in prev}
        L = list(o['days']); last = L[-1]['time'] if L else ''
        fd = far[i]['daily'] if isinstance(far, list) and len(far) == len(ks) else None
        if fd: L += [{'time': t, 'code': fd['weather_code'][j], 'min': fd['temperature_2m_min'][j], 'max': fd['temperature_2m_max'][j], 'pop': fd['precipitation_probability_max'][j] or 0} for j, t in enumerate(fd['time']) if t > last and fd['weather_code'][j] is not None]
        o['daily'] = {'time': [x['time'] for x in L], 'weather_code': [x['code'] for x in L], 'temperature_2m_min': [x['min'] for x in L], 'temperature_2m_max': [x['max'] for x in L], 'precipitation_probability_max': [x['pop'] for x in L]}
        fresh += 'current' in o and NOW.timestamp() * 1000 - o['current']['at'] < 2 * 3600e3
        json.dump(o, open(os.path.join(OUT, k + '.json'), 'w', encoding='utf-8'), ensure_ascii=False, separators=(',', ':'))
    print(NOW.strftime('%m-%d %H:%M'), dict(stat)); print('걸린 시간', round(time.time() - START), {k: (len(v), round(sorted(v)[len(v) // 2], 2), round(max(v), 1)) for k, v in took.items()}); print('지역', len(ks), '지금 날씨 새것', fresh, '측정소', len(st))
    print('날짜 부족한 지역', [R[k]['n'] for k in ks if len(R[k]['daily']['time']) < 7])
    if fresh < len(ks) * .5 or len(st) < 300: sys.exit('받은 값이 너무 적음')
main()
