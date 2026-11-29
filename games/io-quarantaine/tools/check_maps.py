import sys, os
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from collections import deque
from maps import LEVELS
SOLID=set("#%&=!@EX")
DOORS={"D":None,"R":0,"B":1,"Y":2,"X":None}
ENT=set("PzcsbdMhHaAmnopSGKUruytlw")
KEYS={"r":0,"u":1,"y":2}
def fl(ch):
    if ch in "123456789": return int(ch)*0.25
    if ch=="~": return -0.25
    if ch=="C": return 0.75
    return 0.0
ok=True
for name,rows in LEVELS.items():
    H=len(rows); W=len(rows[0])
    bad=[i for i,r in enumerate(rows) if len(r)!=W]
    if bad: print(name,"bad widths rows",bad,[len(rows[i]) for i in bad]); ok=False; continue
    for x in range(W):
        for y in (0,H-1):
            if rows[y][x] not in SOLID: print(name,"border open",x,y,rows[y][x]); ok=False
    for y in range(H):
        for x in (0,W-1):
            if rows[y][x] not in SOLID: print(name,"border open",x,y,rows[y][x]); ok=False
    # hauteurs effectives (entités : mode des voisins)
    F=[[0.0]*W for _ in range(H)]
    for y in range(H):
        for x in range(W):
            c=rows[y][x]
            if c in ENT:
                cnt={}
                for dy in (-1,0,1):
                    for dx in (-1,0,1):
                        if dx==dy==0: continue
                        n=rows[y+dy][x+dx]
                        if n in SOLID or n in ENT or n in DOORS or n=="C": continue
                        cnt[fl(n)]=cnt.get(fl(n),0)+1
                F[y][x]=max(cnt.items(), key=lambda kv:(kv[1],kv[0]))[0] if cnt else 0.0
            else: F[y][x]=fl(c)
    starts=[(x,y) for y in range(H) for x in range(W) if rows[y][x]=="P"]
    if len(starts)!=1: print(name,"starts",starts); ok=False; continue
    # portes encadrées
    for y in range(H):
        for x in range(W):
            c=rows[y][x]
            if c in DOORS:
                ns = rows[y-1][x] in SOLID and rows[y+1][x] in SOLID
                ew = rows[y][x-1] in SOLID and rows[y][x+1] in SOLID
                if not (ns or ew): print(name,"door not framed",x,y,c); ok=False
    # BFS avec clés
    def bfs(keys):
        seen={starts[0]}; q=deque([starts[0]]); found=set(); exit_ok=False
        while q:
            x,y=q.popleft()
            if rows[y][x] in KEYS: found.add(KEYS[rows[y][x]])
            for dx,dy in ((1,0),(-1,0),(0,1),(0,-1)):
                nx,ny=x+dx,y+dy; n=rows[ny][nx]
                if n=="E": exit_ok=True; continue
                if n in "#%&=!@": continue
                if n in DOORS:
                    k=DOORS[n]
                    if k is not None and k not in keys: continue
                    # porte : franchie si cellule opposée libre
                    hn=F[y][x]
                else:
                    hn=F[ny][nx]
                if n not in DOORS and hn - F[y][x] > 0.3 and n != "^" and rows[y][x] != "^": continue
                if (nx,ny) in seen: continue
                if n in DOORS: F[ny][nx]=F[y][x]
                seen.add((nx,ny)); q.append((nx,ny))
        return seen,found,exit_ok
    keys=set()
    for it in range(4):
        seen,found,exit_ok=bfs(keys)
        if found<=keys: break
        keys|=found
    allkeys={KEYS[c] for r in rows for c in r if c in KEYS}
    unreach=[(x,y,rows[y][x]) for y in range(H) for x in range(W) if rows[y][x] in ENT and (x,y) not in seen and rows[y][x] not in "l"]
    mons=sum(1 for r in rows for c in r if c in "zcsbdM")
    print(f"{name}: {W}x{H} exit={'OK' if exit_ok else 'NO'} keys={sorted(keys)}/{sorted(allkeys)} monsters={mons} unreachable={unreach[:12]}")
    if not exit_ok and name != "L4": ok=False
print("ALL OK" if ok else "PROBLEMS")
if "--export" in sys.argv:
    out = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "core", "src", "main", "kotlin", "io", "quarantaine", "world", "LevelMaps.kt")
    with open(out, "w", encoding="utf-8") as f:
        f.write("package io.quarantaine.world\n\n// Fichier généré par tools/check_maps.py --export depuis tools/maps.py. Légende : voir Level.kt.\nobject LevelMaps {\n")
        for name, rows in LEVELS.items():
            f.write(f"    val {name.lower()} = listOf(\n")
            for r in rows: f.write(f'        "{r}",\n')
            f.write("    )\n\n")
        f.write("}\n")
    print("exporté :", out)
