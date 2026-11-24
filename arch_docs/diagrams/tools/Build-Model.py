"""Documentation tooling only. Build source-backed VP input; no application changes."""
from pathlib import Path
import xml.etree.ElementTree as E
import re, json, subprocess, argparse, copy
from diagram_layout import route_activity
from workflow_details import add_details

ROOT = Path(__file__).resolve().parents[3]
OUT = ROOT / 'arch_docs/diagrams'
p = argparse.ArgumentParser(); p.add_argument('--inventory', required=True); p.add_argument('--dot', required=True); p.add_argument('--output')
a = p.parse_args()
if a.output: OUT=Path(a.output)
inv = E.parse(a.inventory).getroot()
classes = {c.get('name'): c for c in inv.findall('classifier') if '.adapter.out.fake' not in c.get('package')}
model = E.Element('project', name='SeasonPlan — архитектурные представления')
mods = ['frontend','workflows','identity','season','work','pollen','ritual','monitoring','response','reporting','reference','notification','audit','shared','bootstrap']
for name in mods:
    E.SubElement(model,'package',id=name,name=name,source='frontend/src' if name=='frontend' else 'backend/src/main/java/com/seasonplan/'+name)

def add(parent,tag,**kw):
    return E.SubElement(parent,tag,{k:str(v) for k,v in kw.items()})
def diagram(key,name,kind,view,notes=''):
    return add(model,'diagram',id=key,name=key+' · '+name,kind=kind,view=view,width=1800,height=1800,notes=notes)
def classifier(name,view):
    key=view+':'+name
    if model.find(f"classifier[@id='{key}']") is None:
        src=classes.get(name)
        if src is None: raise ValueError('Missing source classifier: '+name)
        c=add(model,'classifier',id=key,name=name,package=(src.get('package').split('.')[2] if src is not None else 'season'),kind=(src.get('kind') if src is not None else 'class'),view=view)
        if src is not None:
            c.set('source',src.get('source')+':'+src.get('line'))
            if view=='implementation':
                for tag in ('attribute','operation','literal'):
                    for item in src.findall(tag): c.append(copy.deepcopy(item))
    return key

def operation(owner,name,arity=None):
    ckey=classifier(owner,'implementation')
    src=classes[owner]
    ops=[x for x in src.findall('operation') if x.get('name')==name and (arity is None or len(x.findall('parameter'))==arity)]
    if len(ops)!=1: raise ValueError((owner,name,arity,len(ops)))
    return ckey+'#'+name+'('+','.join(p.get('type') for p in ops[0].findall('parameter'))+')'

def node(d,key,name=None,**kw): return add(d,'node',id=key,name=name or key,**kw)
def edge(d,f,t,name='',kind='dependency',**kw): return add(d,'edge',id=d.get('id')+':e'+str(len(d.findall('edge'))),from_=f,to=t,name=name,kind=kind,**kw)
# Rename Python-reserved XML attribute centrally before writing.

def layout(d,rank='TB'):
    ns=d.findall('node'); es=d.findall('edge'); idx={n.get('id'):i for i,n in enumerate(ns)}
    spacing='nodesep=7,ranksep=16' if d.get('kind')=='communication' else 'nodesep=1.1,ranksep=9' if d.get('kind')=='state' else 'nodesep=1.1,ranksep=1.6'
    lines=['digraph G { graph [rankdir='+rank+',splines=ortho,'+spacing+']; node [shape=box,fixedsize=true,label=""]; edge [arrowhead=none,arrowtail=none];']
    for n in ns:
        w=int(n.get('w','320'));h=int(n.get('h','90'));n.set('w',str(w));n.set('h',str(h))
        lines.append(f'n{idx[n.get("id")]} [width={w/72},height={h/72}];')
    for e in es: lines.append(f'n{idx[e.get("from_")]} -> n{idx[e.get("to")]} ;')
    lines.append('}')
    r=subprocess.run([a.dot,'-Tjson'],input='\n'.join(lines),text=True,capture_output=True,check=True)
    data=json.loads(r.stdout); maxy=float(data['bb'].split(',')[3]); margin=80; top=600 if d.get('kind')=='communication' else 180
    pos={}
    for o in data['objects']:
        n=ns[int(o['name'][1:])]; cx,cy=map(float,o['pos'].split(','));w=int(n.get('w'));h=int(n.get('h'))
        n.set('x',str(round(cx-w/2+margin)));n.set('y',str(round(maxy-cy-h/2+top)))
        pos[n.get('id')]=(round(cx+margin),round(maxy-cy+top))
    for e,o in zip(es,data.get('edges',[])):
        xy=[]
        for draw in o.get('_draw_',[]):
            if draw['op']=='b': xy += [(round(x+margin),round(maxy-y+top)) for x,y in draw['points']]
        pts=[]
        for v in xy:
            if pts and v==pts[-1]:continue
            while len(pts)>1 and ((pts[-2][0]==pts[-1][0]==v[0]) or (pts[-2][1]==pts[-1][1]==v[1])):pts.pop()
            pts.append(v)
        e.set('points',';'.join(f'{x},{y}' for x,y in pts))
    d.set('width',str(round(float(data['bb'].split(',')[2]))+160));d.set('height',str(round(maxy)+top+260))

# 01: logical architecture first; only real business modules, source imports as dependencies.
d=diagram('01-L-packages','Модули системы','package','logical','Показаны реальные модули исходного кода. Стрелка: зависимость Java import; frontend → workflows/identity/notification: HTTP API. Внутренние слои агрегированы. Тесты и fake-адаптеры исключены. bootstrap — реальная точка сборки, не участник бизнес-процессов.')
for m in mods: node(d,m,w=300,h=90)
deps=set()
for c in inv.findall('classifier'):
    if '.adapter.out.fake' in c.get('package'):continue
    if len(c.get('package').split('.')) < 3: continue
    mod=c.get('package').split('.')[2]
    if mod=='bootstrap':continue # composition fanout documented separately; keep overview readable
    for target in re.findall(r'com\.seasonplan\.([a-z]+)\.',c.get('imports','')):
        if target!=mod and target in mods:deps.add((mod,target))
for target in ['workflows','identity','notification']:deps.add(('frontend',target))
for f,t in sorted(deps):edge(d,f,t)
layout(d)
# UC4 class views, focused entities + significant interfaces/services.
entities=['SeasonPlan','RitualSession','ClimateMetric','MagicIncident','CorrectionAction','MagicTask','FairyAssignment','PollenReservation','AuditLogEntry']
rels=[('SeasonPlan','RitualSession','1','0..*'),('SeasonPlan','ClimateMetric','1','0..*'),('SeasonPlan','MagicIncident','1','0..*'),('SeasonPlan','CorrectionAction','1','0..*'),('SeasonPlan','MagicTask','1','0..*'),('MagicTask','FairyAssignment','1','0..*'),('SeasonPlan','PollenReservation','1','0..*'),('SeasonPlan','AuditLogEntry','0..1','0..*'),('MagicIncident','CorrectionAction','0..1','0..*')]
services=['RitualService','MonitoringService','IncidentResponseService','MetricReactionService']
for v,letter in [('use-case','U'),('logical','L'),('implementation','I')]:
    d=diagram('02-'+letter+'-UC4-classes','UC-4 · Выполнение и контроль сезона','class',v,'Проекция UC-4. Связи сущностей — ассоциации по идентификаторам, не композиция. '+('Поля и операции отсутствуют на уровне модели.' if v!='implementation' else 'Показаны объявленные поля и методы важных классов. Сгенерированные record-accessors, equals/hashCode и enum helpers не добавлены. Служебные адаптеры и тесты не показаны.'))
    names=entities+(services+['SeasonLifecycle','AuditTrail','MetricReactions'] if v!='use-case' else [])
    for name in names:
        key=classifier(name,v); c=classes.get(name); detail=v=='implementation'
        rows=0 if not detail else sum(1+len(x.findall('parameter'))//3 for x in c.findall('operation'))+len(c.findall('attribute'))
        node(d,key,w=760 if detail else 330,h=max(100,70+rows*22),detail=str(detail).lower())
    for f,t,fm,tm in rels:edge(d,v+':'+f,v+':'+t,kind='association',fm=fm,tm=tm)
    if v!='use-case':
        for f,t in [('RitualService','RitualSession'),('RitualService','SeasonLifecycle'),('RitualService','AuditTrail'),('MonitoringService','ClimateMetric'),('MonitoringService','MetricReactions'),('MetricReactionService','CorrectionAction'),('IncidentResponseService','MagicIncident'),('IncidentResponseService','CorrectionAction'),('IncidentResponseService','SeasonLifecycle'),('SeasonLifecycle','SeasonPlan')]:edge(d,v+':'+f,v+':'+t)
        edge(d,v+':MetricReactionService',v+':MetricReactions',kind='realization')
    layout(d)
# State machines: UC1 all levels; UC5 additional logical lifecycle as requested.
for v,l in [('use-case','U'),('logical','L'),('implementation','I')]:
    d=diagram('03-'+l+'-UC1-state','UC-1 · Планирование сезона','state',v,'Граница UC-1: DRAFT → SUBMITTED; проверка/возврат показаны как передача в UC-2. Изменение/ошибка не создаёт новый статус. Отправка требует корректных данных и отсутствия конфликтов. '+('Названия перед / обозначают реальный модуль из 01-L-packages.' if v=='logical' else ''))
    for key,title in [('initial',''),('DRAFT','DRAFT'),('SUBMITTED','SUBMITTED')]:node(d,key,title,kind='initial' if key=='initial' else 'state',w=30 if key=='initial' else 450,h=30 if key=='initial' else 100)
    labels={
    'use-case':['Создать план [данные корректны]','Изменить / сохранить [данные корректны]','Отправить [проверки пройдены]'],
    'logical':['frontend → workflows → season / создать; reference / проверить','season / изменить; reference / проверить; audit / записать','season / проверить все окна; audit / зафиксировать отправку'],
    'implementation':['plans.createDraft(draft, role, actorId)','plans.updateDraft(id, draft, role, actorId)','plans.submitForApproval(id, role, actorId)']}[v]
    edge(d,'initial','DRAFT',labels[0],kind='transition',op=operation('SeasonPlanService','createDraft') if v=='implementation' else '')
    edge(d,'DRAFT','DRAFT',labels[1],kind='transition',op=operation('SeasonPlanService','updateDraft') if v=='implementation' else '')
    edge(d,'DRAFT','SUBMITTED',labels[2],kind='transition',op=operation('SeasonPlanService','submitForApproval') if v=='implementation' else '')
    layout(d,'LR')
d=diagram('03-L-UC5-state','UC-5 · Завершение и архивирование','state','logical','Состояние SeasonPlan. reporting формирует версии DRAFT/APPROVED SeasonReport без отдельного статуса плана. approveAndComplete атомарно подтверждает отчёт и завершает сезон. EMERGENCY не имеет разрешённого выхода. CORRECTION → COMPLETED требуется UC-5/SRS, но не реализован: ReportPolicy и SeasonPlan.complete принимают только ACTIVE. Вход в CORRECTION также отсутствует.')
for key in ['ACTIVE','CORRECTION','COMPLETED','ARCHIVED']:node(d,key,w=440,h=100)
for key in ['ACTIVE','CORRECTION']:edge(d,key,'COMPLETED',('reporting → season [итоги подтверждены; блокировок нет]' if key=='ACTIVE' else '«требование; не реализовано» reporting → season'),kind='transition')
edge(d,'COMPLETED','ARCHIVED','reporting → season [актуальный утверждённый отчёт]',kind='transition');layout(d,'LR')
# Activity UC2: real partitions and explicit approval/revision/failure outcomes.
for v,l in [('use-case','U'),('logical','L'),('implementation','I')]:
    d=diagram('04-'+l+'-UC2-activity','UC-2 · Согласование сезонного плана','activity',v,'Предусловие: SUBMITTED; Главный хранитель авторизован. VERIFIED обязателен перед APPROVED. Ошибки чтения/проверки не ведут к изменению плана. save/audit/outbox выполняются в одной локальной транзакции; ошибка записи откатывает её. Уведомление доставляется независимо после COMMIT. Неявные исключения распространяются вызывающему коду без нормального завершения.')
    lanes=['Главный хранитель','Система','Фея-планировщик'] if v=='use-case' else ['frontend','workflows','season','notification']
    for i,lane in enumerate(lanes):add(d,'lane',id=lane,name=lane,x=60+i*480,width=480)
    lane=lambda business: ('Главный хранитель' if business=='frontend' else 'Фея-планировщик' if business=='notification' else 'Система') if v=='use-case' else ('season' if business in ['pollen','reference','audit'] else business)
    rows=[('start','initial',lane('frontend'),'',None),('load','action',lane('frontend'),'Открыть план / историю','getPlan'),('loaded','decision',lane('frontend'),'',None),('error','action',lane('frontend'),'Показать ошибку; решение недоступно',None),('read','action',lane('season'),'Показать параметры и историю','reviewHistory'),('verify','action',lane('season'),'Проверить план; SUBMITTED → VERIFIED','verify'),('choice','decision',lane('season'),'',None),('resources','action',lane('pollen'),'Проверить актуальный подтверждённый резерв',None),('valid','decision',lane('season'),'',None),('return','action',lane('season'),'Вернуть в DRAFT с замечаниями','returnForRevision'),('approve','action',lane('season'),'Утвердить; сохранить дополнительные условия','approve'),('merge','merge',lane('season'),'',None),('save','action',lane('season'),'Сохранить решение','save'),('audit','action',lane('audit'),'Зафиксировать решение в AuditLog','append'),('outbox','action',lane('notification'),'Сохранить событие уведомления','enqueue'),('commit','action',lane('season'),'COMMIT локальной транзакции',None),('done','fork',lane('season'),'',None),('response','action',lane('frontend'),'Показать результат решения',None),('notify','action',lane('notification'),'Доставить уведомление после COMMIT',None),('end','final',lane('frontend'),'',None)]
    impl={'load':'controller.getPlan(id) : SeasonPlanResponse','error':'load error / command exception; no success response','read':'service.reviewHistory(id, actor) : List<AuditLogEntry>','verify':'service.verify(id, role, actorId) : SeasonPlan','resources':'resources.latestFor(id); resources.confirmedFor(id)','return':'service.returnForRevision(id, comment, role, actorId)','approve':'service.approve(id, comment, conditions, role, actorId)','save':'plans.save(plan) : SeasonPlan','audit':'audit.append(plan.id(), action, actorId, comment)','outbox':'outbox.enqueue(event)','commit':'service returns after COMMIT (save + audit + outbox)','response':'controller returns SeasonPlanResponse','notify':'worker.deliverPending() [scheduled; retry on failure]'}
    bindings={'load':('LifecycleController','getPlan',1),'read':('SeasonPlanService','reviewHistory',2),'verify':('SeasonPlanService','verify',3),'return':('SeasonPlanService','returnForRevision',4),'approve':('SeasonPlanService','approve',5),'save':('SeasonPlanRepository','save',1),'audit':('AuditTrail','append',4),'outbox':('NotificationOutbox','enqueue',1)}
    for i,(key,kind,ln,text,_) in enumerate(rows):
        order={'start':0,'load':1,'loaded':2,'error':3,'read':4,'choice':5,'verify':6,'return':7,'approve':8,'merge':9,'commit':10,'done':11,'response':12,'notify':12,'end':13}
        x=60+lanes.index(ln)*480+45;y=250+order.get(key,i)*155
        if key=='error':x=60+lanes.index(ln)*480+45
        w,h=(32,32) if kind in ['initial','final','decision','merge'] else (270,12) if kind=='fork' else (390,90)
        if v=='implementation':text=impl.get(key,text)
        n=node(d,key,text,kind=kind,lane=ln,x=x,y=y,w=w,h=h)
        if v=='implementation' and key in bindings:n.set('op',operation(*bindings[key]))
    paths=[('start','load',''),('load','loaded',''),('loaded','read','загружен'),('loaded','error','ошибка загрузки'),('read','choice',''),('choice','return','вернуть; комментарий'),('choice','verify','согласовать; SUBMITTED'),('verify','approve','VERIFIED; отдельный COMMIT'),('choice','approve','согласовать; VERIFIED'),('return','merge',''),('approve','merge','APPROVED либо DRAFT'),('merge','commit',''),('commit','done',''),('done','response',''),('done','notify',''),('response','end','')]
    # Writes are internal to the service call; do not draw a second save after its return.
    for nn in list(d.findall('node')):
        if nn.get('id') in ['save','audit','outbox','resources','valid']: d.remove(nn)
    if v=='implementation':d.find("node[@id='approve']").set('detail','04-I-UC2-approval-detail')
    if v!='use-case':
        forward=node(d,'forward','workflows: передать решение через SeasonPlanning',kind='action',lane='workflows',x=585,y=1025,w=390,h=90)
        paths=[(f,'forward' if f=='verify' and t=='approve' else t,g) for f,t,g in paths]+[('forward','approve','')]
    # Two terminal paths; delivery has its own final node and never blocks response.
    node(d,'notified','Уведомление обработано',kind='final',lane=lane('notification'),x=60+lanes.index(lane('notification'))*480+380,y=250+13*155,w=32,h=32)
    node(d,'failed','Ошибка',kind='final',lane=lane('frontend'),x=60+lanes.index(lane('frontend'))*480+360,y=250+4*155,w=32,h=32)
    paths += [('error','failed',''),('notify','notified','')]
    ns={n.get('id'):n for n in d.findall('node')}
    for f,t,g in paths:
        s=ns[f];z=ns[t];sx=int(s.get('x'))+int(s.get('w'))//2;sy=int(s.get('y'))+int(s.get('h'));tx=int(z.get('x'))+int(z.get('w'))//2;ty=int(z.get('y'))
        if ty>sy:pts=[(sx,sy),(sx,(sy+ty)//2),(tx,(sy+ty)//2),(tx,ty)]
        else:
            sx=int(s.get('x'))+int(s.get('w')); sy=int(s.get('y'))+int(s.get('h'))//2;tx=int(z.get('x'))+int(z.get('w'));ty=int(z.get('y'))+int(z.get('h'))//2
            corridor=max(sx,tx)+55;pts=[(sx,sy),(corridor,sy),(corridor,ty),(tx,ty)]
        edge(d,f,t,kind='flow',guard=g,points=';'.join(f'{x},{y}' for x,y in pts))
    route_activity(d,edge)
    d.set('width',str(120+len(lanes)*480));d.set('height','2780')
# Sequence UC3: package level is determined by 01; implementation uses real calls.
for v,l in [('use-case','U'),('logical','L'),('implementation','I')]:
    d=diagram('05-'+l+'-UC3-sequence','UC-3 · Подготовка сезона к запуску','sequence',v,'Предусловие: APPROVED. Резерв подтверждён для текущей materialRevision; задачи и назначения соответствуют каталогу. Заполнение ручного чек-листа и markRitualReady — разные команды. Любой blocker запрещает RITUAL_READY; устранение замечаний и повторная проверка выполняются до отдельной команды перехода. Внешний резерв пыльцы не является частью PostgreSQL-транзакции.')
    if v=='use-case':
        participants=[('coord','Координатор талантов','actor'),('keeper','Хранитель Древа Пыльцы','actor'),('system','Система','boundary')]
        messages=[('coord','system','Открыть утверждённый план'),('system','coord','План, резерв, задачи, назначения, чек-лист'),('keeper','system','Подтвердить / уточнить резерв'),('system','keeper','Результат проверки лимитов'),('coord','system','Создать обязательные задачи'),('coord','system','Назначить исполнителей; подтвердить участие'),('coord','system','Выполнить пункты чек-листа'),('coord','system','Запросить готовность к ритуалу'),('system','coord','RITUAL_READY либо причины блокировки')]
    elif v=='logical':
        participants=[(m,m,m) for m in ['frontend','workflows','season','pollen','work','ritual','response','audit']]
        messages=[('frontend','workflows','Открыть подготовку'),('workflows','season','Прочитать APPROVED и каталог'),('workflows','pollen','Подтвердить актуальный резерв'),('pollen','audit','Записать подтверждение'),('workflows','work','Создать задачи / подтвердить назначения'),('work','audit','Записать изменения'),('workflows','season','Выполнить ручные пункты'),('workflows','season','Запросить переход в RITUAL_READY'),('season','workflows','Собрать факты готовности'),('workflows','work','Получить задачи / роли / назначения'),('workflows','pollen','Получить актуальный резерв'),('workflows','response','Получить текущие инциденты'),('workflows','ritual','Оценить собранные факты и закреплённый каталог'),('ritual','workflows','Вернуть список блокировок'),('workflows','season','Вернуть список блокировок'),('season','audit','[нет блокировок] зафиксировать RITUAL_READY'),('season','workflows','Готовность либо ошибки'),('workflows','frontend','Показать результат')]
    else:
        participants=[('controller','controller','LifecycleController'),('pollen','pollen','PollenOperations'),('work','work','WorkPreparation'),('plans','plans','SeasonPlanning'),('service','service','SeasonPlanService'),('checker','checker','ComputedRitualReadinessChecker'),('plan','plan','SeasonPlan'),('audit','audit','AuditTrail')]
        messages=[('controller','plans','get(id)',('SeasonPlanning','get',1)),('controller','pollen','confirmReservation(id, amount, comment, role, actorId)',('PollenOperations','confirmReservation',5)),('controller','work','createTask(id, draft, role, actorId)',('WorkPreparation','createTask',4)),('controller','work','assignFairy(taskId, fairyId, role, talent, status, actorRole, actorId)',('WorkPreparation','assignFairy',7)),('controller','plans','completeItem(id, key, role, actorId)',('SeasonPlanning','completeItem',4)),('controller','plans','markRitualReady(id, role, actorId)',('SeasonPlanning','markRitualReady',3)),('plans','service','markRitualReady(id, role, actorId)',('SeasonPlanService','markRitualReady',3)),('service','checker','blockers(id) : List<String>',('ComputedRitualReadinessChecker','blockers',1)),('checker','service','blockers [empty or errors]'),('service','plan','[no blockers] markRitualReady(actorId, now)',('SeasonPlan','markRitualReady',2)),('service','audit','[no blockers] append(id, SEASON_MARKED_RITUAL_READY, actorId, null)',('AuditTrail','append',4)),('service','plans','[commit succeeds] SeasonPlan / mapped SeasonFacts'),('plans','controller','SeasonFacts or exception; no mutation on blocker')]
    spacing=450;d.set('width',str(180+len(participants)*spacing));height=440+len(messages)*115;d.set('height',str(height+260))
    for i,(key,name,typ) in enumerate(participants):
        ckey='' if typ in ['actor','boundary'] else classifier(typ,'logical' if v=='logical' else v) if v!='logical' else 'module:'+typ
        if v=='logical':ckey='module:'+typ
        add(d,'participant',id=key,name=name,type=ckey,kind='actor' if typ=='actor' else 'object',package=typ if v=='logical' else '',x=90+i*spacing,y=170,w=300,h=height-150)
    for i,msg in enumerate(messages):
        f,t,text,*binding=msg
        add(d,'message',id=d.get('id')+':m'+str(i),from_=f,to=t,text=text,y=330+i*115,kind='reply' if i and ((v=='use-case' and f=='system') or (v=='implementation' and i in [8,11,12]) or (v=='logical' and i in [13,14,16,17])) else 'call',op=operation(*binding[0]) if binding else '')
# Communication UC5: one overview plus an implementation snapshot detail.
for v,l in [('use-case','U'),('logical','L'),('implementation','I')]:
    d=diagram('06-'+l+'-UC5-communication','UC-5 · Завершение сезона','communication',v,'Порядок задан номерами сообщений. generate и approveAndComplete — отдельные команды. Ошибка/неполный или устаревший snapshot: нет подтверждения и COMPLETED. После подтверждения — отдельный archive; export читает только утверждённый снимок. Существующий core; REST/UI UC-5 и постоянный адаптер отчётов в текущем проекте отсутствуют.')
    if v=='use-case':
        participants=[('guardian','Главный хранитель','actor'),('planner','Фея-планировщик','actor'),('system','Система','boundary'),('report','Итоговый отчёт','SeasonReport')]
        messages=[('guardian','system','1','Инициировать завершение'),('system','report','1.1','Проверить работы, инциденты, полноту; сформировать черновик'),('planner','system','2','Уточнить параметры; повторить формирование'),('guardian','system','3','Подтвердить итоги'),('system','report','3.1','[нет блокировок; снимок актуален] утвердить; COMPLETED'),('guardian','system','4','Просмотреть / экспортировать'),('guardian','system','5','Архивировать после утверждения')]
    elif v=='logical':
        participants=[(m,m,'module:'+m) for m in ['frontend','reporting','work','ritual','monitoring','response','pollen','season','audit']]
        messages=[('frontend','reporting','1','Запросить формирование (целевой UI)'),('reporting','work','1.1','Получить результаты обязательных задач'),('reporting','ritual','1.2','Получить результаты ритуала'),('reporting','monitoring','1.3','Получить метрики'),('reporting','response','1.4','Получить инциденты и коррекции'),('reporting','pollen','1.5','Получить расход пыльцы'),('frontend','reporting','2','Подтвердить итоги; повторно проверить снимок'),('reporting','season','2.1','[все проверки пройдены] COMPLETED'),('reporting','audit','2.2','Зафиксировать подтверждение/завершение'),('frontend','reporting','3','Просмотр / экспорт / архивирование'),('reporting','season','3.1','[актуальный утверждённый отчёт] ARCHIVED')]
    else:
        participants=[('chief','Главный хранитель','actor'),('reports','reports','SeasonReportService'),('policy','policy','ReportPolicy'),('report','draft','SeasonReport'),('lifecycle','lifecycle','SeasonLifecycle'),('audit','audit','AuditTrail'),('store','store','SeasonReportRepository')]
        messages=[('chief','reports','1','generate(planId, title, role, actorId)',('SeasonReportService','generate',4)),('reports','policy','1.1','snapshot(plan, catalog, tasks, metrics, incidents, actions, rituals, usage)',('ReportPolicy','snapshot',8)),('reports','store','1.2','nextVersion(planId)',('SeasonReportRepository','nextVersion',1)),('reports','store','1.3','saveDraft(report)',('SeasonReportRepository','saveDraft',1)),('reports','audit','1.4','append(planId, SEASON_REPORT_GENERATED, actorId, reportId)',('AuditTrail','append',4)),('chief','reports','2','approveAndComplete(planId, reportId, role, actorId)',('SeasonReportService','approveAndComplete',4)),('reports','store','2.1','latestDraft(planId)',('SeasonReportRepository','latestDraft',1)),('reports','policy','2.2','snapshot(plan, catalog, tasks, metrics, incidents, actions, rituals, usage)',('ReportPolicy','snapshot',8)),('reports','policy','2.3','requireApprovableSnapshot(current, draft)',('ReportPolicy','requireApprovableSnapshot',2)),('reports','report','2.4','[valid] approve(actorId, now)',('SeasonReport','approve',2)),('reports','store','2.5','[valid] appendApproved(approved)',('SeasonReportRepository','appendApproved',1)),('reports','audit','2.6','[valid] append(planId, SEASON_REPORT_APPROVED, actorId, reportId)',('AuditTrail','append',4)),('reports','lifecycle','2.7','[valid; completing] complete(planId, evidence, actorId)',('SeasonLifecycle','complete',3)),('chief','reports','3','export(planId, format)',('SeasonReportService','export',2)),('chief','reports','4','archive(planId, role, actorId)',('SeasonReportService','archive',3))]
    for i,(key,name,typ) in enumerate(participants):
        ckey=typ if typ.startswith('module:') else '' if typ in ['actor','boundary'] else classifier(typ,v)
        node(d,key,name,type=ckey,kind='actor' if typ=='actor' else 'object',w=360,h=95)
    pairs=[]
    for msg in messages:
        f,t=msg[:2]
        if (f,t) not in pairs:pairs.append((f,t));edge(d,f,t,kind='link')
    layout(d,'LR')
    # Native message views are placed in the corridor belonging to their actual link.
    for pair in pairs:
        e=d.findall('edge')[pairs.index(pair)];ps=[tuple(map(int,p.split(','))) for p in e.get('points').split(';')]
        horizontal=[(s,t) for s,t in zip(ps,ps[1:]) if s[1]==t[1]]
        s,z=max(horizontal,key=lambda st:abs(st[0][0]-st[1][0]))
        group=[(i,m) for i,m in enumerate(messages) if m[:2]==pair]
        for j,(i,msg) in enumerate(group):
            f,t,num,text,*binding=msg
            w=min(abs(s[0]-z[0])-60,max(660,len(text)*9+100));x=(s[0]+z[0]-w)//2;y=s[1]-len(group)*70-24+j*70
            add(d,'message',id=d.get('id')+':m'+str(i),from_=f,to=t,number=num,text=text,link=e.get('id'),x=x,y=max(160,y),w=w,h=58,op=operation(*binding[0]) if binding else '')
# Source SQL schema. Parse DDL outside stored-function bodies, apply ordered table alterations.
tables={}; fks=[]; constraints=[]
def split_commas(text):
    depth=0;quoted=False;start=0;out=[]
    for i,ch in enumerate(text):
        if ch=="'":quoted=not quoted
        if not quoted:
            depth += (ch=='(')-(ch==')')
            if ch==',' and depth==0:out.append(text[start:i].strip());start=i+1
    out.append(text[start:].strip());return out

def col(table,decl):
    m=re.match(r'(\w+)\s+([a-z]+(?:\s+precision)?(?:\s*\([^)]*\))?)(.*)',decl,re.S|re.I)
    if not m: raise ValueError(decl)
    name,typ,rest=m.groups();pk='primary key' in rest.lower();nullable=not(pk or 'not null' in rest.lower())
    tables[table][name]={'name':name,'type':typ.strip(),'nullable':str(nullable).lower(),'pk':str(pk).lower(),'unique':str('unique' in rest.lower()).lower(),'ddl':decl}
    fk=re.search(r'references\s+(\w+)\s*\(([^)]+)\)',rest,re.I)
    if fk:fks.append((table,name,fk[1],fk[2].strip()))
for path in sorted((ROOT/'backend/src/main/resources/db/changelog/changes').glob('*.sql')):
    sql=re.sub(r'\$\$.*?\$\$','FUNCTION_BODY',path.read_text(encoding='utf-8'),flags=re.S)
    sql=re.sub(r'--[^\n]*','',sql)
    for stmt in sql.split(';'):
        stmt=stmt.strip();ct=re.match(r'create table(?: if not exists)?\s+(\w+)\s*\((.*)\)\s*$',stmt,re.S|re.I)
        if ct:
            table,body=ct.groups();tables[table]={}
            for decl in split_commas(body):
                if re.match(r'(constraint|primary|foreign|unique|check)\b',decl,re.I):
                    constraints.append((table,decl))
                    pk=re.search(r'primary key\s*\(([^)]+)\)',decl,re.I)
                    if pk:
                        for name in pk[1].split(','):
                            tables[table][name.strip()]['pk']='true';tables[table][name.strip()]['nullable']='false'
                    fk=re.search(r'foreign key\s*\(([^)]+)\)\s*references\s+(\w+)\s*\(([^)]+)\)',decl,re.I)
                    if fk:
                        fks.append((table,','.join(x.strip() for x in fk[1].split(',')),fk[2],','.join(x.strip() for x in fk[3].split(','))))
                else:col(table,decl)
            continue
        alt=re.match(r'alter table\s+(\w+)\s+(.*)',stmt,re.S|re.I)
        if alt:
            table,body=alt.groups()
            ac=re.match(r'add column(?: if not exists)?\s+(.*)',body,re.S|re.I)
            if ac:col(table,ac[1]);continue
            dc=re.match(r'drop column(?: if exists)?\s+(\w+)',body,re.I)
            if dc:tables[table].pop(dc[1],None);continue
            change=re.match(r'alter column\s+(\w+)\s+(.*)',body,re.S|re.I)
            if change:
                name,action=change.groups()
                if action.lower().startswith('type '):tables[table][name]['type']=action[5:].split(' using ')[0].strip()
                elif action.lower().startswith('drop not null'):tables[table][name]['nullable']='true'
                elif action.lower().startswith('set not null'):tables[table][name]['nullable']='false'
                continue
            constraints.append((table,body))
            fk=re.search(r'foreign key\s*\(([^)]+)\)\s*references\s+(\w+)\s*\(([^)]+)\)',body,re.I)
            if fk:
                fks.append((table,','.join(x.strip() for x in fk[1].split(',')),fk[2],','.join(x.strip() for x in fk[3].split(','))))
        elif re.match(r'create (unique )?index|create .*trigger',stmt,re.I):constraints.append(('',stmt))
# Conceptual ER contains business entities, no technical tables or columns.
d=diagram('07-U-conceptual-ER','Инфологическая модель данных','er','use-case','Сущности предметной области без полей; кардинальности концептуальные. PollenReservation и расход — данные внешнего Древа Пыльцы; в локальной БД сохраняются намерения и доказательства операций, не локальная копия резерва.')
for name in entities+['SeasonReport']:node(d,name,w=340,h=85)
for f,t,fm,tm in rels+[('SeasonPlan','SeasonReport','1','0..*')]:edge(d,f,t,kind='fk',fm=fm,tm=tm)
layout(d)
for v,l in [('logical-data','I-logical'),('physical','I-physical')]:
    d=diagram('07-'+l+'-ER','Даталогическая модель' if v=='logical-data' else 'Полная ER-модель PostgreSQL','er',v,'Схема после миграций 001–018. Все реальные таблицы и столбцы, PK/FK, nullable и типы; технические таблицы здесь являются частью полной БД, но не добавлены в диаграммы workflow-классов. Дерево пыльцы — внешнее хранилище. CHECK, индексы, DEFAULT, триггеры и права: schema-constraints.md и исходные миграции.')
    for table,cols in tables.items():
        n=node(d,table,w=580,h=75+len(cols)*24)
        for c in cols.values():add(n,'column',**c)
    for f,fc,t,tc in dict.fromkeys(fks):
        if f in tables and all(c in tables[f] for c in fc.split(',')):edge(d,t,f,kind='fk',parentColumn=tc,childColumn=fc,fm='0..1' if any(tables[f][c]['nullable']=='true' for c in fc.split(',')) else '1',tm='0..*')
    layout(d)
add_details(model,diagram,node,edge,add,operation,classifier,layout)
# Guard against accidentally importing technical classes and phantom modules.
for e in model.iter():
    if 'from_' in e.attrib:e.set('from',e.attrib.pop('from_'))
E.indent(model)
OUT.mkdir(parents=True,exist_ok=True)
E.ElementTree(model).write(OUT/'model.xml',encoding='utf-8',xml_declaration=True)
(OUT/'schema-constraints.md').write_text('# Database constraints and storage boundary\n\nSource: `backend/src/main/resources/db/changelog/changes/001–018`.\n\nLegacy local `pollen_reservations` remains in the schema. Current authoritative reservations and consumption are remote; migrations 017–018 add local operation evidence.\n\nThe following DDL complements native column/PK/FK models. Migrations remain authoritative for replacement/drop ordering and function bodies.\n\n'+''.join(f'## {t or "Index / trigger"}\n\n```sql\n{s}\n```\n\n' for t,s in constraints),encoding='utf-8')
print(f'{len(model.findall("diagram"))} diagrams; {len(model.findall("classifier"))} classifier projections; {len(tables)} tables')
