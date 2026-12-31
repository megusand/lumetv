# Remove recursos duplicados entre AARs (o Gradle faz isso por prioridade;
# aapt2 manual não). Uso: dedupe_res.py <dir-res> <arquivo-de-vistos>
import os, sys, xml.etree.ElementTree as ET
res, seen_file = sys.argv[1], sys.argv[2]
seen = set()
if os.path.exists(seen_file):
    seen = set(open(seen_file).read().splitlines())
for root, dirs, files in os.walk(res):
    for f in files:
        path = os.path.join(root, f)
        rel = os.path.relpath(path, res)
        kind = rel.split(os.sep)[0].split('-')[0]
        if kind == 'values' and f.endswith('.xml'):
            try: tree = ET.parse(path)
            except Exception: continue
            r = tree.getroot(); changed = False
            for child in list(r):
                name = child.get('name')
                if not name: continue
                key = f"{child.tag}/{name}@{rel.split(os.sep)[0]}"
                # styleable/attr podem repetir entre libs com filhos diferentes;
                # o primeiro (maior prioridade) fica.
                if key in seen:
                    r.remove(child); changed = True
                else:
                    seen.add(key)
            if changed: tree.write(path, encoding='utf-8', xml_declaration=True)
        else:
            key = f"file/{rel}"
            if key in seen:
                os.remove(path)
            else:
                seen.add(key)
open(seen_file, 'w').write('\n'.join(sorted(seen)))
