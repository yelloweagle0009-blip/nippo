# ズバリ暦：四柱推命の5段階の判定（2026-12-13）を、試験の側で別に計算して照らす
#  アプリのログ「占い判定|日|その日の六十干支|点(そろえる前)|点|生まれの日柱|生まれの月柱|吉の五行(木火土金水の0/1)」から、
#  天干・地支の五行（吉 +1／負担 −1）、冲（生まれの日・月の支と向かい合う）−1、刑（生まれの日の支と）−1 を計算し直す。
#  冲・刑の組み合わせは 3rd-in pedia「四柱推命」の一覧（沖6組・三刑殺8組）
import sys
BRANCH_ELEM = [4, 2, 0, 0, 2, 1, 1, 2, 3, 3, 2, 4]
KEI = [(0, 3), (1, 10), (10, 7), (2, 5), (5, 8), (4, 4), (9, 9), (6, 6)]
LEVEL = ['凶', '注意', '平', '吉', '大吉']
rows = [l.split('占い判定|', 1)[1].strip().split('|') for l in open(sys.argv[1], encoding='utf-8', errors='replace') if '占い判定|' in l]
if not rows: print('NG 占い判定のログが無い'); sys.exit(1)
seen = {}
for r in rows: seen[r[0]] = r
ng = 0; dist = {}
for d, r in sorted(seen.items()):
    k, raw, score, cday, cmonth, good = int(r[1]), int(r[2]), int(r[3]), int(r[4]), int(r[5]), [c == '1' for c in r[6]]
    p = (1 if good[(k % 10) // 2] else -1) + (1 if good[BRANCH_ELEM[k % 12]] else -1)
    b, db, mb = k % 12, cday % 12, cmonth % 12
    if (b + 6) % 12 == db: p -= 1
    if (b + 6) % 12 == mb: p -= 1
    if any((x == b and y == db) or (x == db and y == b) for x, y in KEI): p -= 1
    s = max(-2, min(2, p))
    dist[LEVEL[s + 2]] = dist.get(LEVEL[s + 2], 0) + 1
    if p != raw or s != score: ng += 1; print(f'   日{d} 干支{k}：アプリ {raw}/{score}、試験 {p}/{s}')
print(f'{"OK" if ng == 0 else "NG"} 四柱推命の5段階の判定 {len(seen)}日（試験の側で計算し直して {len(seen) - ng}日一致）　内訳 {dist}')
sys.exit(1 if ng else 0)
