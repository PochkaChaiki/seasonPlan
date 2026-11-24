"""Source-backed expanded workflow documentation. Receives the shared model builders."""
from diagram_layout import route_activity

def add_details(model,diagram,node,edge,add,operation,classifier,layout):
    d=diagram('04-I-UC2-approval-detail','UC-2 · SeasonPlanService.approve callback','activity','implementation',
        'Раскрытие approve, не повторный вызов. BEGIN/блокировка плана — CommandTransaction.execute. Только нормальное завершение callback ведёт к COMMIT; исключение любого вызова распространяется владельцу транзакции и вызывает ROLLBACK. rejected → DRAFT только при актуальном резерве, отсутствии подтверждённого резерва и непустой причине. Недоступный/устаревший/неопределённый резерв вызывает ошибку без мутации.')
    lanes=['season','reference','audit','notification']
    for i,lane in enumerate(lanes):add(d,'lane',id=lane,name=lane,x=60+i*540,width=540)
    rows=[
      ('start','initial','season','',None),
      ('begin','action','season','transactions.execute(id, callback) / BEGIN + plan row lock',('CommandTransaction','execute',2)),
      ('load','action','season','plan = get(id); requireApprovable(plan)',('SeasonPlanPolicy','requireApprovable',1)),
      ('lock','action','season','plans.lockSeasonWindows()',('SeasonPlanRepository','lockSeasonWindows',0)),
      ('latest','action','season','latest = resources.latestFor(id)',('ResourceEvidenceSource','latestFor',1)),
      ('confirmed','action','season','confirmed = resources.confirmedFor(id)',('ResourceEvidenceSource','confirmedFor',1)),
      ('review','action','season','decision = SeasonPlanPolicy.reviewResources(id, revision, latest, confirmed)',('SeasonPlanPolicy','reviewResources',4)),
      ('decision','decision','season','',None),
      ('returned','action','season','plan.returnForRevision(decision.comment(), actorId, now)',('SeasonPlan','returnForRevision',3)),
      ('validate','action','reference','calendar.validate(request) : List<String>',('NaturalCalendarValidation','validate',1)),
      ('validatePolicy','action','season','SeasonPlanPolicy.validate(plan, calendarErrors) / throws if invalid',('SeasonPlanPolicy','validate',2)),
      ('windows','action','season','SeasonPlanPolicy.requireNoWindowConflict(plan, plans.findAll())',('SeasonPlanPolicy','requireNoWindowConflict',2)),
      ('approved','action','season','plan.approve(comment, conditions, actorId, now)',('SeasonPlan','approve',4)),
      ('merge','merge','season','',None),
      ('save','action','season','saved = plans.save(plan)',('SeasonPlanRepository','save',1)),
      ('audit','action','audit','entry = audit.append(id, action, actorId, comment)',('AuditTrail','append',4)),
      ('outbox','action','notification','outbox.enqueue(new Event(entry.id(), ...))',('NotificationOutbox','enqueue',1)),
      ('commit','action','season','callback returns saved / COMMIT by transaction owner',None),
      ('end','final','season','',None)]
    for i,(key,kind,lane,text,binding) in enumerate(rows):
        x=60+lanes.index(lane)*540+55;y=260+i*155;w,h=(32,32) if kind in ['initial','final','decision','merge'] else (430,90)
        n=node(d,key,text,kind=kind,lane=lane,x=x,y=y,w=w,h=h)
        if binding:n.set('op',operation(*binding))
    paths=[('start','begin',''),('begin','load',''),('load','lock',''),('lock','latest',''),('latest','confirmed',''),('confirmed','review',''),('review','decision',''),('decision','returned','returnForRevision'),('decision','validate','confirmed; current revision'),('validate','validatePolicy',''),('validatePolicy','windows',''),('windows','approved',''),('returned','merge',''),('approved','merge',''),('merge','save',''),('save','audit',''),('audit','outbox',''),('outbox','commit',''),('commit','end','')]
    for s,t,g in paths:edge(d,s,t,kind='flow',guard=g)
    route_activity(d,edge);d.set('width','2280');d.set('height','3490')

    # UC3 native sequence detail: facts collection belongs to workflows, evaluation to ritual.
    d=diagram('05-I-UC3-readiness','UC-3 · Сбор фактов и оценка готовности','sequence','implementation',
        'Раскрытие ComputedRitualReadinessChecker.blockers(id) → inspect(id). Все чтения и цикл назначений выполняет workflows. ReadinessEvaluation — чистый контракт ritual, не обращается к репозиториям. Авторитетный резерв читается только если requiresResourceAuthority вернул true; ошибка источника распространяется без перехода RITUAL_READY.')
    participants=[('checker','checker','ComputedRitualReadinessChecker'),('seasons','seasons','SeasonQueries'),('evaluation','evaluation','ReadinessEvaluation'),('pollen','pollen','PollenOperations'),('work','work','WorkQueries'),('response','response','ResponseQueries')]
    messages=[
      ('checker','seasons','plan = seasons.get(id)',('SeasonQueries','get',1)),
      ('checker','evaluation','requireCatalog(plan)',('ReadinessEvaluation','requireCatalog',1)),
      ('checker','pollen','latest = findLatestBySeasonPlanId(id)',('PollenOperations','findLatestBySeasonPlanId',1)),
      ('checker','evaluation','needAuthority = requiresResourceAuthority(id, latest)',('ReadinessEvaluation','requiresResourceAuthority',2)),
      ('checker','pollen','[needAuthority] authoritative = findAuthoritativeConfirmedBySeasonPlanId(id)',('PollenOperations','findAuthoritativeConfirmedBySeasonPlanId',1)),
      ('checker','work','tasks = tasksForPlan(id)',('WorkQueries','tasksForPlan',1)),
      ('checker','work','[for each task] assignmentsForTask(task.id())',('WorkQueries','assignmentsForTask',1)),
      ('checker','response','currentIncidents = incidentsForPlan(id)',('ResponseQueries','incidentsForPlan',1)),
      ('checker','evaluation','readiness = evaluate(plan, latest, authoritative, facts, currentIncidents)',('ReadinessEvaluation','evaluate',5)),
      ('evaluation','checker','Readiness { blockers, ... }',None)]
    sequence(d,participants,messages,add,operation,classifier)
    # Native optional authority read and per-task assignment loop.
    for i,m in enumerate(d.findall('message')):
        if i>=5:m.set('y',str(int(m.get('y'))+(130 if i==6 else 180 if i>=7 else 80)))
        if i==4:m.set('operand','authority')
        if i==6:m.set('operand','assignments')
    opt=add(d,'fragment',id='authority-read',operator='opt',x=70,y=700,w=2800,h=190)
    add(opt,'operand',id='authority',guard='needAuthority',y=721,h=169)
    loop=add(d,'fragment',id='assignment-loop',operator='loop',x=70,y=1060,w=2800,h=210)
    add(loop,'operand',id='assignments',guard='for each task in tasks',y=1081,h=189)
    d.set('height',str(int(d.get('height'))+180))
    for p in d.findall('participant'):p.set('h',str(int(p.get('h'))+180))
    main=model.find("diagram[@id='05-I-UC3-sequence']")
    for m in main.findall('message'):
        if int(m.get('y'))>1135:m.set('y',str(int(m.get('y'))+130))
    add(main,'ref',target=d.get('id'),covered='checker,pollen',x=450,y=1180,w=2450,h=85)
    # Explicitly separate success and blocked traces; errors cannot run the success writes.
    for m in main.findall('message'):
        index=int(m.get('id').rsplit('m',1)[1])
        if index>=9:
            m.set('operand','ready')
            m.set('y',str(int(m.get('y'))+(80 if index<11 else 210)))
        if index==12:m.set('text','SeasonFacts [commit succeeds]')
    add(main,'participant',id='repository',name='repository',type=classifier('SeasonPlanRepository','implementation'),kind='object',x=3690,y=170,w=300,h=2420)
    add(main,'message',id=main.get('id')+':save',from_='service',to='repository',text='plans.save(plan) : SeasonPlan',y=1830,kind='call',op=operation('SeasonPlanRepository','save',1),operand='ready')
    add(main,'message',id=main.get('id')+':blocked1',from_='service',to='plans',text='DomainValidationException; no save/audit',y=2220,kind='reply',op='',operand='blocked')
    add(main,'message',id=main.get('id')+':blocked2',from_='plans',to='controller',text='Validation error; plan remains APPROVED',y=2335,kind='reply',op='',operand='blocked')
    fragment=add(main,'fragment',id='readiness-result',operator='alt',x=70,y=1430,w=4060,h=1020)
    add(fragment,'operand',id='ready',guard='blockers.isEmpty()',y=1451,h=690)
    add(fragment,'operand',id='blocked',guard='not blockers.isEmpty()',y=2141,h=309)
    # All messages retain chronological order, including the inserted save.
    messages=main.findall('message')
    for m in messages:main.remove(m)
    for m in sorted(messages,key=lambda x:int(x.get('y'))):main.append(m)
    main.set('width','4230');main.set('height','2900')
    for p in main.findall('participant'):p.set('h','2420')

    # Approval reconstructs the same complete snapshot as generation before comparing equality.
    d=diagram('06-I-UC5-snapshot','UC-5 · Источники SeasonReport.Snapshot','communication','implementation',
        'Раскрытие SeasonReportService.snapshot(plan). Выполняется при generate И повторно внутри approveAndComplete до requireApprovableSnapshot. Чтения не заменяются общим выдуманным сервисом. Локальная блокировка плана не обеспечивает атомарность с удалённым Древом Пыльцы. Номер задаёт порядок; y не означает время.')
    ps=[('reports','reports','SeasonReportService'),('catalog','catalog','CatalogVersionProvider'),('tasks','tasks','RequiredTaskResults'),('metrics','metrics','MetricQueries'),('response','response','ResponseQueries'),('rituals','rituals','RitualQueries'),('pollen','pollen','PollenOperations'),('policy','policy','ReportPolicy')]
    calls=[('reports','catalog','1.1','catalog.forPlan(id)',('CatalogVersionProvider','forPlan',1)),('reports','tasks','1.2','tasks.requiredResults(id)',('RequiredTaskResults','requiredResults',1)),('reports','metrics','1.3','metrics.forPlan(id)',('MetricQueries','forPlan',1)),('reports','response','1.4','response.incidentsForPlan(id)',('ResponseQueries','incidentsForPlan',1)),('reports','response','1.5','response.correctionsForPlan(id)',('ResponseQueries','correctionsForPlan',1)),('reports','rituals','1.6','rituals.forPlan(id)',('RitualQueries','forPlan',1)),('reports','pollen','1.7','pollen.usage(id).orElse(null)',('PollenOperations','usage',1)),('reports','policy','1.8','ReportPolicy.snapshot(plan, version, tasks, metrics, incidents, actions, rituals, usage)',('ReportPolicy','snapshot',8))]
    communication(d,ps,calls,node,edge,add,operation,classifier,layout)


def sequence(d,participants,messages,add,operation,classifier):
    width=180+len(participants)*470;last=330+(len(messages)-1)*120;d.set('width',str(width));d.set('height',str(last+500))
    for i,(key,name,typ) in enumerate(participants):add(d,'participant',id=key,name=name,type=classifier(typ,'implementation'),kind='object',x=90+i*470,y=170,w=300,h=last+100)
    for i,(s,t,text,binding) in enumerate(messages):add(d,'message',id=d.get('id')+':m'+str(i),from_=s,to=t,text=text,y=330+i*120,kind='reply' if binding is None else 'call',op=operation(*binding) if binding else '')


def communication(d,participants,messages,node,edge,add,operation,classifier,layout):
    for key,name,typ in participants:node(d,key,name,type=classifier(typ,'implementation'),kind='object',w=380,h=95)
    pairs=[]
    for msg in messages:
        pair=msg[:2]
        if pair not in pairs:pairs.append(pair);edge(d,*pair,kind='link')
    layout(d,'LR')
    for pair in pairs:
        e=d.findall('edge')[pairs.index(pair)];pts=[tuple(map(int,p.split(','))) for p in e.get('points').split(';')]
        s,t=max([(s,t) for s,t in zip(pts,pts[1:]) if s[1]==t[1]],key=lambda st:abs(st[0][0]-st[1][0]))
        group=[(i,m) for i,m in enumerate(messages) if m[:2]==pair]
        for j,(i,msg) in enumerate(group):
            src,dst,num,text,binding=msg;w=min(abs(s[0]-t[0])-60,max(660,len(text)*9+100))
            add(d,'message',id=d.get('id')+':m'+str(i),from_=src,to=dst,number=num,text=text,link=e.get('id'),x=(s[0]+t[0]-w)//2,y=max(160,s[1]-len(group)*70-24+j*70),w=w,h=58,op=operation(*binding))
