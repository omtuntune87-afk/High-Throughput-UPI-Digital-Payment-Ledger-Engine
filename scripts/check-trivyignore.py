import re, sys, datetime

path = sys.argv[1] if len(sys.argv) > 1 else '.trivyignore'
today = datetime.date.today()
bad = []
entries = 0
for i, line in enumerate(open(path), 1):
    line = line.strip()
    if not line or line.startswith('#'):
        continue
    entries += 1
    m = re.search(r'expires:\s*(\d{4}-\d{2}-\d{2})', line)
    if not re.search(r'justification:\s*\S', line, re.I):
        bad.append(f'{path}:{i}: missing justification')
    if not m:
        bad.append(f'{path}:{i}: missing expires: YYYY-MM-DD')
        continue
    try:
        exp = datetime.date.fromisoformat(m.group(1))
    except ValueError:
        bad.append(f'{path}:{i}: invalid expiry date {m.group(1)}')
        continue
    if exp < today:
        bad.append(f'{path}:{i}: expired {exp} (today {today})')
if bad:
    print('Invalid .trivyignore entries:')
    for b in bad:
        print(' - ' + b)
    sys.exit(1)
print(f'.trivyignore OK ({entries} entries, all justified and unexpired as of {today})')
