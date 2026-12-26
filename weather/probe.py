"""열쇠가 되는지 보고 측정소 이름을 뽑는다. 열쇠와 주소는 절대 찍지 않는다."""
import os, json, urllib.request, urllib.parse, urllib.error, datetime as D
raw = os.environ['DATA_KEY'].strip(); K = urllib.parse.unquote(raw) if '%' in raw else raw
def call(name, base, q):
    try:
        with urllib.request.urlopen(base + '?' + urllib.parse.urlencode(dict(q, serviceKey=K)), timeout=25) as r: code, t = r.status, r.read().decode('utf-8', 'replace')
    except urllib.error.HTTPError as e: code, t = e.code, e.read().decode('utf-8', 'replace')
    except Exception as e: print(name, '실패', type(e).__name__); return None
    for s in (raw, K, urllib.parse.quote(K, safe='')): t = t.replace(s, '***')
    try: return json.loads(t)
    except Exception: print(name, code, '알 수 없는 답:', t[:300]); return None
a = call('에어코리아', 'https://apis.data.go.kr/B552584/ArpltnInforInqireSvc/getCtprvnRltmMesureDnsty', dict(returnType='json', numOfRows=1000, pageNo=1, sidoName='전국', ver='1.3'))
if a:
    b = a['response'].get('body') or {}; it = b.get('items') or []; print('에어코리아', a['response']['header'], b.get('totalCount'), len(it)); print(json.dumps(it[:2], ensure_ascii=False))
    print(json.dumps({s: [x['stationName'] for x in it if x['sidoName'] == s] for s in sorted({x['sidoName'] for x in it})}, ensure_ascii=False))
n = D.datetime.utcnow() + D.timedelta(hours=9)
B = 'https://apis.data.go.kr/1360000/VilageFcstInfoService_2.0/'
h = n - D.timedelta(minutes=45)
for nm, op, q in (('실황', 'getUltraSrtNcst', dict(base_date=h.strftime('%Y%m%d'), base_time=h.strftime('%H00'))), ('초단기', 'getUltraSrtFcst', dict(base_date=h.strftime('%Y%m%d'), base_time=h.strftime('%H30') if h.minute >= 30 else (h - D.timedelta(hours=1)).strftime('%H30'))), ('단기', 'getVilageFcst', dict(base_date=(n - D.timedelta(days=1)).strftime('%Y%m%d'), base_time='2300'))):
    k = call(nm, B + op, dict(q, dataType='JSON', numOfRows=1000, pageNo=1, nx=92, ny=131))
    if k: b = k['response'].get('body') or {}; it = (b.get('items') or {}).get('item') or []; print(nm, k['response']['header'], b.get('totalCount'), json.dumps(it[:9], ensure_ascii=False)[:1500]); print(sorted({x['fcstDate'] for x in it if 'fcstDate' in x}))
