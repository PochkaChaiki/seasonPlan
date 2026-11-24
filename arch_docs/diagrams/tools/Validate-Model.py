"""Read-only native save/reopen inspection for diagram documentation, not application tests."""
from pathlib import Path
import xml.etree.ElementTree as E
import hashlib,json,sys
out=Path(sys.argv[1]);spec=E.parse(out/'model.xml').getroot();native=E.parse(out/'native-reopened.xml').getroot()
errors=[];warnings=[]
def check(ok,text):
    if not ok:errors.append(text)
def rect(s):return tuple(map(int,s.split(',')))
def perimeter(pt,r):
    x,y,w,h=r;px,py=pt
    return (x-3<=px<=x+w+3 and min(abs(py-y),abs(py-y-h))<=3) or (y-3<=py<=y+h+3 and min(abs(px-x),abs(px-x-w))<=3)
nd={d.get('id'):d for d in native.findall('diagram')}
check(set(nd)=={d.get('id') for d in spec.findall('diagram')},'Diagram set differs')
cs={c.get('id'):c for c in native.findall('classifier')}
for c in spec.findall('classifier'):
    saved=cs.get(c.get('id'));check(saved is not None,'Missing classifier '+c.get('id'))
    if saved is None:continue
    for tag in ['attribute','operation']:
        check(len(c.findall(tag))==len(saved.findall(tag)),f'{c.get("id")} {tag} count differs')
    check([(a.get('name'),a.get('type'),a.get('visibility')) for a in c.findall('attribute')]==[(a.get('name'),a.get('type'),a.get('visibility')) for a in saved.findall('attribute')],c.get('id')+' attribute signatures')
    def signatures(classifier):return [(o.get('name'),o.get('returns') or '',[(p.get('name'),p.get('type')) for p in o.findall('parameter')]) for o in classifier.findall('operation')]
    check(signatures(c)==signatures(saved),c.get('id')+' operation signatures')
    if c.get('view')!='implementation':check(not saved.findall('attribute') and not saved.findall('operation'),'Populated abstraction '+c.get('id'))
for p in native.findall('package'):
    check(p.get('name') in {p.get('name') for p in spec.findall('package')},'Unexpected package '+p.get('name'))
for d in spec.findall('diagram'):
    key=d.get('id');saved=nd.get(key)
    if saved is None:continue
    check((out/'previews'/f'{key}.svg').exists(),key+' SVG missing')
    check((out/'previews'/f'{key}.png').exists(),key+' PNG missing')
    ss={s.get('id'):s for s in saved.findall('shape')}
    for s in saved.findall('shape'):
        x,y,w,h=rect(s.get('bounds'));check(w>0 and h>0,key+' nonpositive shape '+s.get('id'))
        if s.get('type')=='Note':check(bool(s.get('name')) and s.get('name')==s.get('documentation'),key+' empty/mismatched note')
    saved_edges={e.get('id'):e for e in saved.findall('edge')}
    for es in d.findall('edge'):
        if es.get('childColumn'):
            actual=saved_edges.get(es.get('id'))
            expected=set(zip(es.get('parentColumn').split(','),es.get('childColumn').split(',')))
            observed={tuple(pair.split(':')) for pair in actual.get('columnPairs','').split(';') if pair} if actual is not None else set()
            check(expected==observed,key+' FK column pairs '+es.get('id'))
    for message in d.findall('message'):
        sid=message.get('id');sm=ss.get(sid) if d.get('kind')=='communication' else saved_edges.get(sid)
        check(sm is not None,key+' missing message '+sid)
        if sm is not None and message.get('op'):check(sm.get('operation')==message.get('op'),key+' wrong operation '+sid)
        if sm is not None and d.get('kind')=='communication':check(rect(sm.get('bounds'))==tuple(int(message.get(k)) for k in ['x','y','w','h']),key+' message moved '+sid)
        if message.get('operand'):
            operand=ss.get(key+':'+message.get('operand'))
            check(operand is not None and sid in operand.get('messages','').split(','),key+' operand membership '+sid)
    for ref in d.findall('ref'):
        sr=ss.get(key+':ref:'+ref.get('target'));check(sr is not None and sr.get('refersTo')==ref.get('target')+':frame',key+' interaction ref missing')
    for es in d.findall('node'):
        if d.get('kind')=='activity' and es.get('detail'):
            ns=ss.get(key+':'+es.get('id'));check(ns is not None and es.get('detail') in ns.get('references','').split(','),key+' missing activity detail reference')
    for edge in saved.findall('edge'):
        check(edge.get('from')==edge.get('fromShape') and edge.get('to')==edge.get('toShape'),key+' endpoint identity mismatch '+edge.get('id'))
        pts=[tuple(map(int,p.split(','))) for p in edge.get('points','').split(';') if p]
        check(len(set(pts))>=2,key+' degenerate route '+edge.get('id'))
        if edge.get('captionVisible')=='true':check(edge.get('captionSide')=='1',key+' nonstandard caption mode '+edge.get('id'))
        for n in d.findall('node'):
            nid=n.get('id') if d.get('kind')=='class' else 'package:'+n.get('id') if d.get('kind')=='package' else key+':'+n.get('id')
            if nid in [edge.get('fromShape'),edge.get('toShape')]:continue
            if not all(n.get(a) for a in ['x','y','w','h']):continue
            x,y,w,h=[int(n.get(a)) for a in ['x','y','w','h']]
            for a,b in zip(pts,pts[1:]):
                crosses=(a[0]==b[0] and x+2<a[0]<x+w-2 and max(min(a[1],b[1]),y+2)<min(max(a[1],b[1]),y+h-2)) or (a[1]==b[1] and y+2<a[1]<y+h-2 and max(min(a[0],b[0]),x+2)<min(max(a[0],b[0]),x+w-2))
                check(not crosses,key+' route crosses node '+n.get('id')+' '+edge.get('id'))
        if d.get('kind')!='sequence' and len(pts)>1:
            for end,pt in [('from',pts[0]),('to',pts[-1])]:
                s=ss.get(edge.get(end+'Shape'))
                if s is not None:check(perimeter(pt,rect(s.get('bounds'))),key+' detached '+end+' '+edge.get('id'))
    if d.get('kind') in ['class','package','state','er']:
        expected={n.get('id'):n for n in d.findall('node')}
        for nid,n in expected.items():
            sid=nid if d.get('kind') in ['class'] else 'package:'+nid if d.get('kind')=='package' else key+':'+nid
            s=ss.get(sid);check(s is not None,key+' missing shape '+nid)
            if s is not None:check(rect(s.get('bounds'))==tuple(int(n.get(k)) for k in ['x','y','w','h']),key+' changed bounds '+nid)
    if d.get('kind')=='er':
        tables={t.get('name'):t for t in native.findall('table') if t.get('id').startswith(key+':')}
        for n in d.findall('node'):
            t=tables.get(n.get('name'));check(t is not None,key+' missing table '+n.get('name'))
            if t is not None:
                check({c.get('name') for c in n.findall('column')}=={c.get('name') for c in t.findall('column')},key+' column set '+n.get('name'))
                for c in n.findall('column'):
                    sc=t.find(f"column[@name='{c.get('name')}']")
                    if sc is not None:
                        for attr in ['type','nullable','pk']:check(sc.get(attr)==c.get(attr),key+' column '+n.get('name')+'.'+c.get('name')+' '+attr)
report={'project':'SeasonPlan.vpp','sha256':hashlib.sha256((out/'SeasonPlan.vpp').read_bytes()).hexdigest(),'diagramCount':len(nd),'errors':errors,'warnings':warnings,'checks':['native separate-process reopen','native SVG and PNG exports','diagram coverage','source-backed classifier member counts','unpopulated abstraction classifiers','real modules only','registered note text','model/shape endpoint identity','perimeter endpoints (except sequence lifeline messages)','saved graph bounds','complete schema column and PK/nullable inventory','native caption side','exact operation links and signatures','communication message saved bounds','composite FK column mappings','interaction operand membership and native navigation','routes avoid unrelated workflow nodes'],'notPerformed':['full desktop mouse/drag automation','application runtime tests (no production code changed)']}
(out/'validation.json').write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf-8')
print(json.dumps(report,ensure_ascii=False,indent=2))
if errors:raise SystemExit(1)
