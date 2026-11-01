"""리플 있음(B) / 없음(A) 실측 채점 — 정답셋 대비 영향 범위·범위 판정·위험도·근거 유효성·회차 간 편차."""
import json, glob, os, statistics as st, itertools, sys
# 사용법: score.py <실험 폴더> <정답셋 폴더=cr/gold> [결과 JSON 저장 경로]
EXP = sys.argv[1]
GOLD = sys.argv[2] if len(sys.argv) > 2 else "cr/gold"
OUT = sys.argv[3] if len(sys.argv) > 3 else os.path.join(EXP, "rows.json")
PFX = {"SOURCE": "sources", "SQL": "sql", "SCREEN": "screens", "TABLE": "tables", "CODE": "codes",
       "SERVER": "servers", "COMPONENT": "components", "NETWORK": "network"}

def key(im):
    t = str(im.get("target", "")).strip()
    if t.startswith("sample-project/"): t = t[len("sample-project/"):]
    return PFX.get(str(im.get("kind", "")).upper(), "?") + ":" + t

def lines(path):
    for base in ("sbA/sample-project", "sbA/sample-infra", "sbA"):
        p = os.path.join(EXP, base, path)
        if os.path.isfile(p):
            with open(p, encoding="utf-8", errors="ignore") as f: return sum(1 for _ in f)
    return None

def ev_ok(ev):
    if not ev or ":" not in str(ev): return False
    path, _, ln = str(ev).rpartition(":")
    if path.startswith("sample-project/"): path = path[len("sample-project/"):]
    n = lines(path)
    try: return n is not None and 1 <= int(ln) <= n
    except ValueError: return False

def load(run):
    d = os.path.join(EXP, "runs", run)
    res = json.load(open(os.path.join(d, "result.json"), encoding="utf-8"))
    if run.startswith("A"):
        out = dict(impacts=res.get("impacts", []), scope=res.get("scope"), risk=res.get("risk"),
                   effort=(res.get("effortMd") or {}), rejections=None,
                   interfaces=res.get("interfaces", []), incidents=res.get("incidents", []),
                   advisories=[a.get("id") + ":" + str(a.get("verdict")) for a in res.get("advisories", []) if isinstance(a, dict)],
                   procedures=res.get("procedures", []), batches=res.get("batches", []))
    else:
        sf = glob.glob(os.path.join(d, "work", "sessions", "*.json"))
        s = json.load(open(sf[0], encoding="utf-8"))
        c = s.get("context") or {}
        out = dict(impacts=(s.get("trace") or {}).get("impacts", []), scope=(s.get("scope") or {}).get("decision"),
                   risk=(s.get("risk") or {}).get("level"), effort=s.get("effort") or {},
                   rejections=sum((s.get("rejections") or {}).values()), completed=s.get("phase") == "DONE",
                   interfaces=[x["id"] for x in c.get("interfaces", [])], incidents=[x["docId"] for x in c.get("incidents", [])],
                   advisories=[x["docId"] + ":" + x["verdict"] for x in c.get("advisories", [])],
                   procedures=[x["docId"] for x in c.get("procedures", [])], batches=[x["id"] for x in c.get("batches", [])])
    out["secs"] = (res.get("finishedAt") or 0) - (res.get("startedAt") or 0)
    return out

def score(run, gold):
    r = load(run); e = gold["expected"]
    gt = set(e["modifyTargets"])
    got = {key(i) for i in r["impacts"] if not i.get("newItem")}
    tp = got & gt
    evs = [i.get("evidence") for i in r["impacts"] if not i.get("newItem")]
    bad = [x for x in evs if not ev_ok(x)]
    return dict(run=run, recall=len(tp) / len(gt) if gt else 1, precision=len(tp) / len(got) if got else 0,
                missed=sorted(gt - got), extra=len(got - gt), evidenceBad=len(bad), evidenceTotal=len(evs),
                scopeOk=r["scope"] == e["scope"], riskOk=r["risk"] == e["risk"], scope=r["scope"], risk=r["risk"],
                effMin=float(r["effort"].get("min") or 0), effMax=float(r["effort"].get("max") or 0),
                rejections=r["rejections"], secs=r["secs"], set=sorted(got),
                links=dict(interfaces=sorted(r["interfaces"]), batches=sorted(r["batches"]), incidents=sorted(r["incidents"]),
                           advisories=sorted(r["advisories"]), procedures=sorted(r["procedures"])))

def jacc(a, b):
    a, b = set(a), set(b); return len(a & b) / len(a | b) if a | b else 1

rows = []
for d in sorted(glob.glob(os.path.join(EXP, "runs", "*-CR-*"))):
    run = os.path.basename(d)
    if not os.path.exists(os.path.join(d, "result.json")): continue
    cr = run[2:8]
    try: rows.append(dict(cond=run[0], cr=cr, **score(run, json.load(open(f"{GOLD}/{cr}.json", encoding="utf-8")))))
    except Exception as ex: print("ERR", run, ex)
json.dump(rows, open(OUT, "w", encoding="utf-8"), ensure_ascii=False, indent=1)
for r in rows:
    print(f"{r['run']:12} rec={r['recall']:.2f} prec={r['precision']:.2f} ev불량={r['evidenceBad']}/{r['evidenceTotal']} "
          f"범위={r['scope']}{'✓' if r['scopeOk'] else '✗'} 위험={r['risk']}{'✓' if r['riskOk'] else '✗'} "
          f"공수={r['effMin']}~{r['effMax']} 거부={r['rejections']} {r['secs']}s 놓침={r['missed']}")
