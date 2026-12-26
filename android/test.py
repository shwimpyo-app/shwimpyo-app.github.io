"""가상 기기에 설치하고, 근무를 옮기고, 위젯을 홈 화면에 놓아 화면을 찍는다."""
import base64, datetime, json, os, re, subprocess, sys, time
os.makedirs('shots', exist_ok=True)
def adb(*a, raw=False):
    r = subprocess.run(['adb', *a], capture_output=True, timeout=60)
    return r.stdout if raw else r.stdout.decode('utf-8', 'replace') + r.stderr.decode('utf-8', 'replace')
def shot(n): open(f'shots/{n}.png', 'wb').write(adb('exec-out', 'screencap', '-p', raw=True))
def nodes():
    adb('shell', 'uiautomator', 'dump', '/sdcard/u.xml')
    x = adb('shell', 'cat', '/sdcard/u.xml')
    return [(m[1], m[2], [int(v) for v in m.group(3, 4, 5, 6)]) for m in re.finditer(r'text="([^"]*)"[^>]*?content-desc="([^"]*)"[^>]*?bounds="\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]"', x)]
def find(pat, wait=30):
    end = time.time() + wait; last = end + 60
    while True:
        if time.time() > last: return None
        ns = nodes()
        # 가상 기기의 홈 화면 등이 느려서 뜬 창만 닫는다. 우리 앱이 멈춘 것은 그대로 실패로 둔다
        if any("isn't responding" in t and '쉼표' not in t for t, c, b in ns):
            for t, c, b in ns:
                if t == 'Wait': print('가상 기기 응답 없음 창을 닫음'); adb('shell', 'input', 'tap', str((b[0] + b[2]) // 2), str((b[1] + b[3]) // 2))
            time.sleep(2); end = max(end, time.time() + 15); continue
        for t, c, b in ns:
            if (re.search(pat, t) or re.search(pat, c)) and b[3] > b[1]: return t or c, b
        if time.time() > end: return None
        time.sleep(1)
def tap(pat, wait=30):
    f = find(pat, wait)
    if not f: shot('fail'); print('못 찾음:', pat, nodes()); print(adb('logcat', '-d', '-t', '4000', 'chromium:V', 'AndroidRuntime:E', '*:S')[-6000:]); sys.exit(1)
    b = f[1]; adb('shell', 'input', 'tap', str((b[0] + b[2]) // 2), str((b[1] + b[3]) // 2)); time.sleep(1.5)
for _ in range(60):
    if '1 received' in adb('shell', 'ping', '-c', '1', '-W', '1', 'shwimpyo-app.github.io'): break
    time.sleep(1)
# 가상 기기의 홈 화면이 느려 뜨는 응답 없음 창은 숨기고, 우리 앱이 멈췄는지는 끝에서 기록으로 본다
adb('shell', 'settings', 'put', 'global', 'hide_error_dialogs', '1')
print('지난 판:', adb('install', 'old.apk'))
r = adb('install', '-r', 'shift.apk'); print('덮어 설치:', r)
if 'Success' not in r: sys.exit(1)
# 가족과 같이 보는 방을 진짜 저장소에 잠깐 만든다. 끝나면 지운다
import atexit, secrets, urllib.request
try: from cryptography.hazmat.primitives.ciphers.aead import AESGCM
except ImportError:
    subprocess.run([sys.executable, '-m', 'pip', 'install', '-q', '--break-system-packages', 'cryptography'], check=True)
    from cryptography.hazmat.primitives.ciphers.aead import AESGCM
rid, rkey = secrets.token_urlsafe(32), secrets.token_bytes(32)
def b64(b): return base64.urlsafe_b64encode(b).decode().rstrip('=')
def room(method, path='', obj=None):
    iv = secrets.token_bytes(12)
    body = None if obj is None else json.dumps(b64(iv) + '.' + b64(AESGCM(rkey).encrypt(iv, json.dumps(obj, ensure_ascii=False).encode(), None))).encode()
    u = 'https://shwimpyo-59aa6-default-rtdb.asia-southeast1.firebasedatabase.app/r/' + rid + path + '.json'
    urllib.request.urlopen(urllib.request.Request(u, body, method=method), timeout=20).read()
atexit.register(room, 'DELETE')
day = (datetime.datetime.strptime(adb('shell', 'date', '+%Y-%m-%d').strip(), '%Y-%m-%d') - datetime.datetime(1970, 1, 1)).days
state = {'shifts': [{'id': 'a', 'name': '주간', 'short': '주', 'color': '#f5a30a', 'off': False}, {'id': 'c', 'name': '야간', 'short': '야', 'color': '#5468e0', 'off': False}, {'id': 'd', 'name': '휴무', 'short': '휴', 'color': '#ee5d62', 'off': True}],
         'pattern': ['c', 'c', 'd', 'a', 'a', 'd'], 'anchor': day, 'overrides': {}, 'marks': {}, 'notes': {str(day + 2): '교회'}, 'setup': True, 'theme': 'sky', 'look': 'light'}
room('PUT', '/s', {})
room('PUT', '/e/testtest1', {'n': day, 'x': '병원 3시', 'c': 3, 'b': '엄마', 't': 1})
d = base64.urlsafe_b64encode(json.dumps(dict(state, room={'i': rid, 'k': b64(rkey), 'm': False}), ensure_ascii=False).encode()).decode().rstrip('=')
print(adb('shell', 'am', 'start', '-a', 'android.intent.action.VIEW', '-d', f'shiftapp://import?d={d}', 'kr.shiftapp'))
adb('shell', 'settings', 'put', 'system', 'font_scale', '1.1'); time.sleep(.5); adb('shell', 'settings', 'put', 'system', 'font_scale', '1.0')
def fail(m): shot('fail'); print(m, nodes()); print(adb('logcat', '-d', '-t', '4000', 'chromium:V', 'AndroidRuntime:E', '*:S')[-6000:]); sys.exit(1)
if not find(r'2일 뒤', 60): fail('옮긴 근무가 안 보임')
shot('1_app')
print('두 번째 옮기기:', adb('shell', 'am', 'start', '-a', 'android.intent.action.VIEW', '-d', f'shiftapp://import?d={d}', 'kr.shiftapp'))
tap(r'^바꾸기$'); time.sleep(3)
if not find(r'2일 뒤', 20): fail('두 번째 옮기기 실패')
tap(r'^설정$'); shot('2_set')
tap(r'^위젯 · 날씨'); shot('2_widget')
tap(r'^날씨 지역$'); time.sleep(1); shot('3_city')
for _ in range(3):
    if find(r'^(강릉)$', 1): break
    adb('shell', 'input', 'swipe', '500', '1600', '500', '1000', '400')
tap(r'^강릉$')
tap(r'홈 화면에 위젯 놓기'); time.sleep(2); shot('4_pin')
tap(r'(?i)^(add to home screen|홈 화면에 추가|add automatically|add)$')
time.sleep(12); adb('shell', 'input', 'keyevent', 'HOME'); time.sleep(3); shot('5_home')
w = find(r'야간, 다음 휴무 2일 뒤', 40)
if not w:
    for _ in range(3):
        adb('shell', 'input', 'swipe', '900', '1200', '150', '1200', '200'); time.sleep(2)
        w = find(r'야간, 다음 휴무 2일 뒤', 3)
        if w: break
shot('5_home')
if not w: print('위젯이 안 보임', nodes()); print(adb('logcat', '-d', '-t', '200', '*:E')); sys.exit(1)
print('위젯:', w)
if '강릉' not in w[0]: print('날씨가 없음'); sys.exit(1)
if not re.search('미세먼지 (좋음|보통|나쁨|최악) \\(.+ 측정소\\)', find(r'야간, 다음 휴무 2일 뒤', 5)[0]): print('측정소 미세먼지가 없음', find(r'야간, 다음 휴무 2일 뒤', 5)); sys.exit(1)
print('위젯 전체:', find(r'야간, 다음 휴무 2일 뒤', 5)[0])
md = adb('shell', 'date', '+%m%d').strip()
if '1226' <= md <= '1231' and '1일 새해 첫날' not in find(r'야간, 다음 휴무 2일 뒤', 5)[0]: print('위젯에 공휴일이 없음', w); sys.exit(1)
if '오늘 일정 병원 3시' not in find(r'야간, 다음 휴무 2일 뒤', 5)[0]: print('위젯에 같이 보는 일정이 없음'); sys.exit(1)
# 앱을 닫아 둔 채 가족이 새 일정을 넣으면 위젯이 스스로 받아 와야 한다
adb('shell', 'am', 'kill', 'kr.shiftapp'); room('PUT', '/e/testtest2', {'n': day + 1, 'x': '학교 행사', 'c': 2, 'b': '엄마', 't': 2})
adb('root'); time.sleep(3); adb('wait-for-device')   # 위젯 받는 곳은 밖에 열려 있지 않아 관리자 권한으로 부른다
print(adb('shell', 'am', 'broadcast', '-a', 'kr.shiftapp.TICK', '-n', 'kr.shiftapp/.ShiftWidget'))
g = find(r'일 일정 학교 행사', 40); shot('5_family')
if not g: print('앱을 닫으면 새 일정을 못 받음', nodes()); sys.exit(1)
print('같이 보는 일정:', g[0])
if '28일 일정 교회' not in g[0] and '일 일정 교회' not in g[0]: print('앞날 메모가 없음'); sys.exit(1)
# 위젯을 아래로 늘리면 가운데에 다가오는 일정이 나온다
b = g[1]; cx = str((b[0] + b[2]) // 2); adb('shell', 'input', 'swipe', cx, str(b[3] - 60), cx, str(b[3] - 60), '1500'); time.sleep(1.5); shot('5_resize')
adb('shell', 'input', 'swipe', cx, str(b[3]), cx, str(b[3] + 620), '1500'); time.sleep(2); adb('shell', 'input', 'keyevent', 'HOME'); time.sleep(2)
g = find(r'다가오는 일정 .*교회', 15); shot('5_tall'); print('늘린 위젯:', g)
if not g: print('다가오는 일정 목록이 없음', nodes()); sys.exit(1)
adb('unroot'); time.sleep(3); adb('wait-for-device')
crash = adb('logcat', '-d', '-b', 'crash')
if 'kr.shiftapp' in crash: print(crash); sys.exit(1)

# ---------- 알람 ----------
adb('shell', 'pm', 'grant', 'kr.shiftapp', 'android.permission.POST_NOTIFICATIONS')
def now(): return datetime.datetime.strptime(adb('shell', 'date', '+%Y-%m-%dT%H:%M:%S').strip(), '%Y-%m-%dT%H:%M:%S')
def booked(): return re.findall(r'triggerTime=(\S+ \S+)', adb('shell', 'dumpsys', 'alarm').split('Next alarm clock information')[-1][:600])
def playing(): return 'usage=USAGE_ALARM' in ''.join(l for l in adb('shell', 'dumpsys', 'audio').splitlines() if 'state:started' in l)
def awake(): return 'mWakefulness=Awake' in adb('shell', 'dumpsys', 'power')
def bad(m): shot('fail'); print('실패:', m); print(adb('logcat', '-d', '-t', '3000', 'AndroidRuntime:E', 'ActivityManager:W', 'chromium:V', '*:S')[-5000:]); print(adb('shell', 'dumpsys', 'alarm')[:0]); sys.exit(1)
def put(alarms, ov=None):
    s = dict(state, alarms=alarms, overrides=ov or {})
    x = base64.urlsafe_b64encode(json.dumps(s, ensure_ascii=False).encode()).decode().rstrip('=')
    adb('shell', 'am', 'start', '-a', 'android.intent.action.VIEW', '-d', f'shiftapp://import?d={x}', 'kr.shiftapp')
    tap(r'^바꾸기$'); time.sleep(4)
def al(i, s, t, n, nx=False): return {'id': i, 's': s, 'h': t.hour, 'm': t.minute, 'n': n, 'on': True, 'next': nx}
def sleep_until(t):
    while now() < t: time.sleep(1)
tz = adb('shell', 'getprop', 'persist.sys.timezone').strip(); print('시간대', tz, now())
if now().hour == 23 and now().minute > 40: print('자정 근처라 알람 시험을 미룸'); time.sleep(1500)
day = (now() - datetime.datetime(1970, 1, 1)).days; state['anchor'] = day   # 오늘 야간, 모레 휴무
adb('shell', 'am', 'start', '-n', 'kr.shiftapp/.MainActivity'); time.sleep(3)
# 1) 오늘은 야간: 주간 알람(먼저)은 안 울리고 야간 알람(1분 뒤)만 울려야 한다
b = (now() + datetime.timedelta(minutes=2)).replace(second=0)
put([al('x1', 'a', b, '주간기상'), al('x2', 'c', b + datetime.timedelta(minutes=1), '야간기상')])
shot('6_alarm_home')
adb('shell', 'input', 'keyevent', '223'); time.sleep(2)
if awake(): bad('화면이 안 꺼짐')
sleep_until(b + datetime.timedelta(seconds=25))
if awake() or playing(): bad('야간인데 주간 알람이 울림')
sleep_until(b + datetime.timedelta(seconds=68))
if not awake(): bad('화면이 안 켜짐')
if not find(r'^야간기상$', 10): bad('알람 화면이 안 뜸')
if not playing(): print(adb('shell', 'dumpsys', 'audio')[:3000]); bad('소리가 안 남')
shot('7_ring'); print('1 야간 알람 울림, 주간 알람 안 울림')
tap(r'^5분 뒤 다시$'); time.sleep(2)
if playing(): bad('다시 울림을 눌렀는데 소리가 계속 남')
a = adb('shell', 'dumpsys', 'alarm')
if 'kr.shiftapp.SNOOZE' not in a: bad('5분 뒤 예약이 없음')
print('2 5분 뒤 다시 예약됨')
adb('shell', 'input', 'keyevent', '224'); adb('shell', 'wm', 'dismiss-keyguard'); time.sleep(2)
adb('shell', 'am', 'start', '-n', 'kr.shiftapp/.MainActivity'); time.sleep(3)
# 3) 하루만 휴무로 바꾸면 오늘 알람은 안 울리고 다음 근무일로 넘어간다. 다음 날 알람은 전날 근무를 본다
c = (now() + datetime.timedelta(minutes=2)).replace(second=0)
put([al('x3', 'c', c, '휴무시험')], {str(day): 'd'})
adb('shell', 'input', 'keyevent', '223'); sleep_until(c + datetime.timedelta(seconds=15))
if awake() or playing(): bad('휴무로 바꿨는데 울림')
print('3 휴무로 바꾼 날은 안 울림')
# 4) 폰을 껐다 켜도 예약이 남는다. 앱은 열지 않는다
adb('shell', 'input', 'keyevent', '224'); adb('shell', 'wm', 'dismiss-keyguard'); time.sleep(1)
adb('shell', 'am', 'start', '-n', 'kr.shiftapp/.MainActivity'); time.sleep(3)
e = (now() + datetime.timedelta(minutes=6)).replace(second=0)
put([al('x4', 'c', e, '재부팅시험')])
time.sleep(12)
subprocess.run(['adb', 'reboot'], timeout=60); time.sleep(8)
subprocess.run(['adb', 'wait-for-device'], timeout=180)
for _ in range(120):
    if adb('shell', 'getprop', 'sys.boot_completed').strip() == '1': break
    time.sleep(1)
print('다시 켜짐', now(), '울릴 시각', e)
if now() > e: bad('재부팅이 너무 오래 걸림')
for _ in range(60):
    if 'kr.shiftapp.FIRE' in adb('shell', 'dumpsys', 'alarm'): break
    time.sleep(1)
else: bad('재부팅 뒤 예약이 사라짐')
adb('shell', 'input', 'keyevent', '223'); sleep_until(e + datetime.timedelta(seconds=8))
if not find(r'^재부팅시험$', 15) or not playing(): bad('재부팅 뒤 알람이 안 울림')
tap(r'^끄기$'); time.sleep(2)
if playing(): bad('껐는데 소리가 남')
print('4 재부팅 뒤에도 울리고 꺼짐')
crash = adb('logcat', '-d', '-b', 'crash')
if 'kr.shiftapp' in crash: print(crash); sys.exit(1)
if 'ANR in kr.shiftapp' in adb('logcat', '-d', '-b', 'all', 'ActivityManager:E', '*:S'): bad('우리 앱이 멈춘 적이 있음')
print('통과')
