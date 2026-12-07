import com.vp.plugin.*;
import com.vp.plugin.diagram.*;
import com.vp.plugin.diagram.shape.*;
import com.vp.plugin.diagram.connector.*;
import com.vp.plugin.model.*;
import com.vp.plugin.model.factory.IModelElementFactory;
import java.awt.Color;
import java.awt.Font;
import java.awt.Point;
import java.awt.Dimension;
import java.awt.geom.Point2D;
import java.io.File;
import java.nio.file.Files;
import java.util.*;
import javax.swing.SwingUtilities;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.*;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import org.w3c.dom.*;

/** Native documentation tooling. Compile for VP 18.1 bundled Java 11, not application JVM. */
public class SeasonPlanDiagramPlugin implements VPPlugin, VPPluginCommandLineSupport {
    final ApplicationManager app=ApplicationManager.instance();
    final DiagramManager dm=app.getDiagramManager();
    final IModelElementFactory f=IModelElementFactory.instance();
    final Map<String,IPackage> packages=new LinkedHashMap<>();
    final Map<String,IClass> types=new LinkedHashMap<>();
    final Map<String,IPackage> viewPackages=new LinkedHashMap<>();
    final Map<String,IModel> viewModels=new LinkedHashMap<>();
    final Map<String,IOperation> operations=new LinkedHashMap<>();
    final Map<String,IDiagramUIModel> diagramById=new LinkedHashMap<>();
    final Map<IShapeUIModel,Element> finalMessageBounds=new LinkedHashMap<>();
    static final Color INK=new Color(38,57,75), BLUE=new Color(233,243,253);
    public void loaded(VPPluginInfo i){} public void unloaded(){}
    interface Work {void run() throws Exception;}
    static void edt(Work w)throws Exception {
        if(SwingUtilities.isEventDispatchThread()){w.run();return;}
        Throwable[] error=new Throwable[1]; SwingUtilities.invokeAndWait(()->{try{w.run();}catch(Throwable t){error[0]=t;}});
        if(error[0]!=null)throw new Exception(error[0]);
    }
    public void invoke(String[] raw){
        String[] a=raw.length==1?raw[0].split("\\|",-1):raw;
        try {
            if(a.length!=3)throw new IllegalArgumentException("mode|model.xml|output directory required");
            File out=new File(a[2]);out.mkdirs();
            if(a[0].equals("generate")){
                Document doc=readSpec(new File(a[1]),"project");
                projectDiagrams(doc);
                edt(()->generate(doc));edt(()->{});edt(()->{});
                edt(()->{for(Map.Entry<IShapeUIModel,Element> entry:finalMessageBounds.entrySet()){IShapeUIModel s=entry.getKey();Element ms=entry.getValue();bounds(s,ms);s.getCaptionUIModel().setBounds(n(ms,"x"),n(ms,"y"),n(ms,"w"),n(ms,"h")-10);} linkDetails(doc);});edt(()->{});
                edt(()->{if(!app.getProjectManager().saveProjectAs(new File(out,"SeasonPlan.vpp")))throw new IllegalStateException("Native save failed");});
            } else if(a[0].equals("inspect")){edt(()->inspect(out));edt(()->{});}
            else throw new IllegalArgumentException(a[0]);
            Files.writeString(new File(out,a[0]+"-success.txt").toPath(),"OK\n");
        }catch(Throwable t){t.printStackTrace();try{Files.writeString(new File(a[2],"failure.txt").toPath(),t.toString());}catch(Exception ignored){}throw new RuntimeException(t);}
    }
    static Document readSpec(File file,String root)throws Exception {
        // Use the Java 11 parser; VP also bundles an older Xerces that lacks these JAXP properties.
        DocumentBuilderFactory xml=DocumentBuilderFactory.newDefaultInstance();
        xml.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING,true);
        xml.setFeature("http://apache.org/xml/features/disallow-doctype-decl",true);
        xml.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD,"");
        xml.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA,"");
        xml.setXIncludeAware(false);
        xml.setExpandEntityReferences(false);
        Document doc=xml.newDocumentBuilder().parse(file);
        if(!root.equals(doc.getDocumentElement().getTagName()))throw new IllegalArgumentException("Expected <"+root+">");
        return doc;
    }
    static java.util.List<Element> projectDiagrams(Document doc){
        java.util.List<Element> diagrams=kids(doc.getDocumentElement(),"diagram");
        if(diagrams.isEmpty())throw new IllegalArgumentException("Expected at least one diagram");
        Set<String> ids=new HashSet<>();
        for(Element d:diagrams){
            String key=d.getAttribute("id");
            if(!key.matches("[A-Za-z0-9][A-Za-z0-9_-]*")||!ids.add(key))throw new IllegalArgumentException("Invalid diagram id: "+key);
            if(d.getAttribute("name").isBlank())throw new IllegalArgumentException("Expected diagram name: "+key);
            if(!Set.of("package","class","state","er","activity","sequence","communication").contains(d.getAttribute("kind")))throw new IllegalArgumentException("Unknown diagram kind: "+key);
        }
        return diagrams;
    }
    static java.util.List<Element> kids(Element p,String tag){
        java.util.List<Element> result=new ArrayList<>();
        for(Node n=p.getFirstChild();n!=null;n=n.getNextSibling())if(n instanceof Element&&((Element)n).getTagName().equals(tag))result.add((Element)n);
        return result;
    }
    static int n(Element e,String key){return Integer.parseInt(e.getAttribute(key));}
    static boolean yes(Element e,String key){return e.getAttribute(key).equals("true");}
    void tag(IModelElement m,String id){
        ITaggedValueContainer c=m.getTaggedValues();if(c==null){c=f.createTaggedValueContainer();m.setTaggedValues(c);}
        ITaggedValue v=c.getTaggedValueByName("sourceId");if(v==null){v=c.createTaggedValue();v.setName("sourceId");v.setType(ITaggedValue.TYPE_STRING);}v.setValue(id);
    }
    static String id(IModelElement m){if(m==null||m.getTaggedValues()==null)return "";ITaggedValue v=m.getTaggedValues().getTaggedValueByName("sourceId");return v==null?"":v.getValueAsString();}
    void style(IShapeUIModel s,Color fill,int font){
        s.setRequestDefaultSize(false);s.setRequestFitSize(false);s.setDisplayStereotypeIcon(false);
        s.getFillColor().setColor1(fill);s.getFillColor().setColor2(fill);s.setBackground(fill);s.setForeground(INK);
        s.getElementFont().setValues("Arial",Font.PLAIN,font,INK);
    }
    void bounds(IShapeUIModel s,Element e){s.setRequestDefaultSize(false);s.setRequestFitSize(false);s.setBounds(n(e,"x"),n(e,"y"),n(e,"w"),n(e,"h"));}
    void setup(IDiagramUIModel d,Element spec){
        d.setName(spec.getAttribute("name"));d.setDocumentation(spec.getAttribute("id"));d.setZoomRatio(1.0);
        d.setAutoFitShapesSize(false);d.setAlignToGrid(false);d.setGridVisible(false);d.setRequestValidateSnapToGrid(false);d.setDiagramBackground(Color.WHITE);
        d.setConnectorStyle(IConnectorUIModel.CS_RECTI_LINEAR);d.setShowTaggedValues(false);
        diagramById.put(spec.getAttribute("id"),d);
        System.out.println("AUTHOR "+spec.getAttribute("id"));
    }
    IShapeUIModel note(IDiagramUIModel d,String key,String text,int x,int y,int w,int h,int font){
        IShapeUIModel s=(IShapeUIModel)dm.createDiagramElement(d,IShapeTypeConstants.SHAPE_TYPE_NOTE);
        String html="<html><body style=\"font-family:Arial;font-size:"+font+"pt\">"+text.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\n","<br>")+"</body></html>";
        IModelElement m=s.getModelElement();if(m==null)throw new IllegalStateException("Unregistered note");m.setName(text);m.setHTMLDocumentation(html);tag(m,key);
        style(s,new Color(255,250,231),font);s.setBounds(x,y,w,h);s.resetCaption();s.setBounds(x,y,w,h);return s;
    }
    void banners(IDiagramUIModel d,Element spec){
        int w=n(spec,"width");note(d,spec.getAttribute("id")+":title",spec.getAttribute("name"),40,20,w-80,90,23);
        note(d,spec.getAttribute("id")+":notes",spec.getAttribute("notes"),40,n(spec,"height")-240,w-80,210,16);d.modified();
    }
    IPackage viewPackage(String view,String module){
        String key=view+":"+module;if(viewPackages.containsKey(key))return viewPackages.get(key);
        IModel vm=viewModels.get(view);if(vm==null){vm=f.createModel();vm.setName(view);viewModels.put(view,vm);}
        IPackage p=f.createPackage();vm.addChild(p);p.setName(module);tag(p,"package:"+module);viewPackages.put(key,p);return p;
    }
    void generate(Document doc){
        ProjectManager pm=app.getProjectManager();if(!pm.saveProject()||!pm.newProject())throw new IllegalStateException("Cannot create clean project");
        Element root=doc.getDocumentElement();pm.getProject().setName(root.getAttribute("name"));
        for(Element p:kids(root,"package")){
            IPackage m=f.createPackage();m.setName(p.getAttribute("name"));m.setDocumentation(p.getAttribute("source"));tag(m,"package:"+p.getAttribute("id"));packages.put(p.getAttribute("id"),m);
            // A subsystem representative is a classifier in a real module, never an instance of Package.
            IClass rep=f.createClass();rep.setName(p.getAttribute("name"));rep.addStereotype("subsystem");m.addChild(rep);tag(rep,"module:"+p.getAttribute("id"));types.put("module:"+p.getAttribute("id"),rep);
        }
        for(Element c:kids(root,"classifier")){
            IClass m=f.createClass();m.setName(c.getAttribute("name"));m.setDocumentation(c.getAttribute("source")+"\n"+c.getAttribute("view")+" projection; source-declared members; generated boilerplate implicit.");
            tag(m,c.getAttribute("id"));viewPackage(c.getAttribute("view"),c.getAttribute("package")).addChild(m);m.setName(c.getAttribute("name"));types.put(c.getAttribute("id"),m);
            String kind=c.getAttribute("kind");if(kind.equals("interface"))m.addStereotype("Interface");if(kind.equals("record"))m.addStereotype("record");if(kind.equals("enum"))m.addStereotype("Enumeration");
            for(Element a:kids(c,"attribute")){
                IAttribute v=m.createAttribute();v.setName(a.getAttribute("name"));v.setType(a.getAttribute("type"));v.setVisibility(a.getAttribute("visibility"));v.setReadOnly(yes(a,"readonly"));v.setScope(yes(a,"static")?IAttribute.SCOPE_CLASSIFIER:IAttribute.SCOPE_INSTANCE);
            }
            for(Element o:kids(c,"operation")){
                IOperation op=m.createOperation();op.setName(o.getAttribute("name"));op.setReturnType(o.getAttribute("returns"));op.setVisibility(o.getAttribute("visibility"));op.setStatic(yes(o,"static"));op.setAbstract(yes(o,"abstract"));
                if(yes(o,"constructor"))op.addStereotype("create");
                for(Element p:kids(o,"parameter")){IParameter param=op.createParameter();param.setName(p.getAttribute("name"));param.setType(p.getAttribute("type"));param.setDirection(IParameter.DIRECTION_IN);}
                StringJoiner signature=new StringJoiner(",");for(Element p:kids(o,"parameter"))signature.add(p.getAttribute("type"));
                String key=c.getAttribute("id")+"#"+op.getName()+"("+signature+")";
                if(operations.containsKey(key))throw new IllegalStateException("Ambiguous operation "+key);operations.put(key,op);tag(op,key);
            }
            for(Element l:kids(c,"literal"))m.createEnumerationLiteral().setName(l.getAttribute("name"));
        }
        for(Element spec:kids(root,"diagram")){
            switch(spec.getAttribute("kind")){
                case "activity":activity(spec);break;case "sequence":sequence(spec);break;case "communication":communication(spec);break;default:graph(spec);
            }
        }
    }
    IOperation op(String key){IOperation o=operations.get(key);if(o==null)throw new IllegalStateException("Missing operation "+key);return o;}
    Point[] points(String text){String[] ts=text.split(";");Point[] ps=new Point[ts.length];for(int i=0;i<ts.length;i++){String[] xy=ts[i].split(",");ps[i]=new Point(Integer.parseInt(xy[0]),Integer.parseInt(xy[1]));}return ps;}
    void pin(IConnectorUIModel c,IShapeUIModel s,Point p,boolean from){
        int dx=p.x-s.getX(),dy=p.y-s.getY();Point2D ratio=new Point2D.Double((double)dx/s.getWidth(),(double)dy/s.getHeight());
        if(from){c.setFromPinType(IConnectorUIModel.PINTYPE_RATIO);c.setFromPinRatio(ratio);c.setFromShapeXDiff(dx);c.setFromShapeYDiff(dy);c.setUseFromShapeCenter(false);}
        else{c.setToPinType(IConnectorUIModel.PINTYPE_RATIO);c.setToPinRatio(ratio);c.setToShapeXDiff(dx);c.setToShapeYDiff(dy);c.setUseToShapeCenter(false);}
    }
    IConnectorUIModel connect(IDiagramUIModel d,IRelationship r,IShapeUIModel from,IShapeUIModel to,Point[] ps){
        IConnectorUIModel c=(IConnectorUIModel)dm.createConnector(d,r,from,to,ps);c.setFromShape(from);c.setToShape(to);c.setConnectorStyle(IConnectorUIModel.CS_RECTI_LINEAR);
        c.setForeground(INK);c.setBackground(Color.WHITE);c.getLineModel().setColor(INK);c.getLineModel().setWeight(1.3f);c.getLineModel().setTransparency(0);c.getLineModel().applySetting();
        pin(c,from,ps[0],true);pin(c,to,ps[ps.length-1],false);c.clearPoints();for(Point p:ps)c.addPoint(p);
        c.setRequestRebuild(true);c.setRequestRebuildFromEnd(true);c.setRequestRebuildToEnd(true);c.getElementFont().setValues("Arial",Font.PLAIN,14,INK);c.resetCaption();
        ICaptionUIModel cap=c.getCaptionUIModel();cap.setSide(ICaptionUIModel.SIDE_NONE);cap.setVisible(r.getName()!=null&&!r.getName().isEmpty());return c;
    }
    void label(IConnectorUIModel c,String text,Point[] ps){
        ICaptionUIModel cap=c.getCaptionUIModel();if(text.isEmpty()){cap.setVisible(false);return;}
        int best=0;double length=0;for(int i=0;i<ps.length-1;i++)if(ps[i].distance(ps[i+1])>length){best=i;length=ps[i].distance(ps[i+1]);}
        Point p=ps[best],q=ps[best+1];int w=Math.min(900,Math.max(180,text.length()*8+35));cap.setSide(ICaptionUIModel.SIDE_NONE);cap.setVisible(true);
        int x=(p.x+q.x)/2-w/2,y=(p.y+q.y)/2-44;
        java.awt.Rectangle chosen=new java.awt.Rectangle(x,y,w,36);
        for(int delta:new int[]{-44,14,-88,54}){java.awt.Rectangle candidate=new java.awt.Rectangle(x,(p.y+q.y)/2+delta,w,36);boolean clear=true;for(IDiagramElement item:c.getDiagramUIModel().toDiagramElementArray())if(item instanceof IShapeUIModel&&!(item.getModelElement() instanceof IMessage)){java.awt.Rectangle box=new java.awt.Rectangle(item.getX(),item.getY(),item.getWidth(),item.getHeight());if(candidate.intersects(box))clear=false;}if(clear){chosen=candidate;break;}}
        cap.setBounds(chosen.x,chosen.y,chosen.width,chosen.height);
    }
    void graph(Element spec){
        String kind=spec.getAttribute("kind"),key=spec.getAttribute("id"),view=spec.getAttribute("view");
        String dtype=kind.equals("package")?IDiagramTypeConstants.DIAGRAM_TYPE_PACKAGE_DIAGRAM:kind.equals("state")?IDiagramTypeConstants.DIAGRAM_TYPE_STATE_DIAGRAM:kind.equals("er")?IDiagramTypeConstants.DIAGRAM_TYPE_ER_DIAGRAM:IDiagramTypeConstants.DIAGRAM_TYPE_CLASS_DIAGRAM;
        IDiagramUIModel d=dm.createDiagram(dtype);setup(d,spec);
        IModelElement owner=null;IRegion region=null;
        if(kind.equals("state")){IStateMachine machine=f.createStateMachine();machine.setName(spec.getAttribute("name"));machine.setDiagramId(d.getId());machine.setPrecondition(spec.getAttribute("notes"));tag(machine,key+":machine");region=f.createRegion();machine.addChild(region);region.setName("SeasonPlan lifecycle");owner=region;}
        int dataModel=view.equals("use-case")?IDBTable.DATA_MODEL_CONCEPTUAL:view.equals("logical-data")?IDBTable.DATA_MODEL_LOGICAL:IDBTable.DATA_MODEL_PHYSICAL;
        if(d instanceof IERDiagramUIModel){IERDiagramUIModel er=(IERDiagramUIModel)d;er.setDataModel(dataModel);er.setShowColumnTypes(!view.equals("use-case"));er.setShowColumnUserType(true);er.setShowExtraColumnProperties(true);er.setPointForeignKeyEndToColumn(false);er.setShowSchemaName(false);}
        Map<String,IModelElement> models=new LinkedHashMap<>();Map<String,IShapeUIModel> shapes=new LinkedHashMap<>();
        for(Element ns:kids(spec,"node")){
            String nid=ns.getAttribute("id");IModelElement m;
            if(kind.equals("package"))m=packages.get(nid);
            else if(kind.equals("class"))m=types.get(nid);
            else if(kind.equals("state")){
                m=ns.getAttribute("kind").equals("initial")?region.createInitialPseudoState():region.createState2();m.setName(ns.getAttribute("name"));tag(m,key+":"+nid);
            }else{
                IDBTable table=f.createDBTable();table.setDataModel(dataModel);IModel dataOwner=viewModels.get("data-"+view);if(dataOwner==null){dataOwner=f.createModel();dataOwner.setName("data-"+view);viewModels.put("data-"+view,dataOwner);}dataOwner.addChild(table);table.setName(ns.getAttribute("name"));tag(table,key+":"+nid);m=table;
                for(Element cs:kids(ns,"column")){
                    IDBColumn col=table.createDBColumn();col.setName(cs.getAttribute("name"));String sqlType=cs.getAttribute("type");java.util.regex.Matcher mt=java.util.regex.Pattern.compile("([a-z]+)(?:\\((\\d+)(?:,\\s*(\\d+))?\\))?").matcher(sqlType);int len=0,scale=0;String base=sqlType;if(mt.matches()){base=mt.group(1);len=mt.group(2)==null?0:Integer.parseInt(mt.group(2));scale=mt.group(3)==null?0:Integer.parseInt(mt.group(3));}col.setType(base,len,scale);col.setTypeName(sqlType);col.setUserType(sqlType);col.setNullable(yes(cs,"nullable"));col.setPrimaryKey(yes(cs,"pk"));col.setUnique(yes(cs,"unique"));col.setDocumentation(cs.getAttribute("ddl"));tag(col,key+":"+nid+":"+col.getName());
                }
            }
            if(m==null)throw new IllegalStateException("Missing model "+nid);
            IShapeUIModel s=(IShapeUIModel)dm.createDiagramElement(d,m);style(s,kind.equals("state")&&ns.getAttribute("kind").equals("initial")?Color.BLACK:BLUE,kind.equals("class")&&yes(ns,"detail")?14:18);
            if(s instanceof IPackageUIModel)((IPackageUIModel)s).setShowOwnerOption(IPackageUIModel.SHOW_OWNER_NONE);
            if(s instanceof IClassUIModel){IClassUIModel cs=(IClassUIModel)s;boolean detail=yes(ns,"detail");cs.setDisplayAsRobustnessAnalysisIcon(false);cs.setInterfaceBall(false);cs.setShowAttributeType(detail?IClassUIModel.ATTR_SHOW_TYPE_ALL:IClassUIModel.ATTR_SHOW_TYPE_NONE);cs.setShowOperationType(detail?IClassUIModel.OP_SHOW_TYPE_ALL:IClassUIModel.OP_SHOW_TYPE_NONE);cs.setShowOperationSignature(true);cs.setShowParameterNameInOperationSignature(true);cs.setShowOwnerOption(IClassUIModel.SHOW_OWNER_NONE);cs.setWrapMembers(true);}
            bounds(s,ns);s.resetCaption();bounds(s,ns);if(kind.equals("state")&&ns.getAttribute("kind").equals("initial")){m.setName("");s.getCaptionUIModel().setVisible(false);}models.put(nid,m);shapes.put(nid,s);
        }
        dm.openDiagram(d);for(Element ns:kids(spec,"node"))bounds(shapes.get(ns.getAttribute("id")),ns);
        for(Element es:kids(spec,"edge")){
            String from=es.getAttribute("from"),to=es.getAttribute("to"),rk=es.getAttribute("kind");IRelationship r;
            switch(rk){
                case "association":
                    IAssociation assoc=f.createAssociation();IAssociationEnd ae=(IAssociationEnd)assoc.getFromEnd(),be=(IAssociationEnd)assoc.getToEnd();ae.setMultiplicity(es.getAttribute("fm"));be.setMultiplicity(es.getAttribute("tm"));ae.setAggregationKind(IAssociationEnd.AGGREGATION_KIND_NONE);be.setAggregationKind(IAssociationEnd.AGGREGATION_KIND_NONE);r=assoc;break;
                case "realization":r=f.createRealization();break;
                case "transition":r=f.createTransition2();if(owner!=null)owner.addChild(r);break;
                case "fk":
                    IDBForeignKey fk=f.createDBForeignKey();fk.i_setIgnoreFromToElemChange(true);fk.setDataModel(dataModel);fk.setFromMultiplicity(es.getAttribute("fm").equals("0..1")?IDBForeignKey.FROM_MULTIPLICITY_ZERO_TO_ONE:IDBForeignKey.FROM_MULTIPLICITY_ONE);fk.setToMultiplicity(IDBForeignKey.TO_MULTIPLICITY_ZERO_TO_MANY);r=fk;break;
                default:r=f.createDependency();
            }
            boolean reverse=rk.equals("realization");r.setFrom(models.get(reverse?to:from));r.setTo(models.get(reverse?from:to));r.setName(es.getAttribute("name"));tag(r,es.getAttribute("id"));
            if(r instanceof IDBForeignKey&&!es.getAttribute("childColumn").isEmpty()){
                String[] childNames=es.getAttribute("childColumn").split(","),parentNames=es.getAttribute("parentColumn").split(",");
                for(int ix=0;ix<childNames.length;ix++){
                    IDBColumn child=((IDBTable)models.get(to)).getDBColumnByName(childNames[ix]),parent=((IDBTable)models.get(from)).getDBColumnByName(parentNames[ix]);
                    if(child==null||parent==null)throw new IllegalStateException("Foreign key column missing "+es.getAttribute("id"));IDBForeignKeyConstraint constraint=f.createDBForeignKeyConstraint();constraint.setForeignKey((IDBForeignKey)r);constraint.setRefColumn(parent);child.addForeignKeyConstraint(constraint);
                }
            }
            if(!es.getAttribute("op").isEmpty()){
                ICallEvent ev=f.createCallEvent();ev.setName(op(es.getAttribute("op")).getName());ev.setOperation(op(es.getAttribute("op")));((ITransition2)r).addTrigger(ev);
            }
            Point[] ps=points(es.getAttribute("points"));if(reverse)Collections.reverse(Arrays.asList(ps));IConnectorUIModel c=connect(d,r,shapes.get(reverse?to:from),shapes.get(reverse?from:to),ps);label(c,r.getName(),ps);
        }
        banners(d,spec);
    }
    void activity(Element spec){
        String key=spec.getAttribute("id");IActivityDiagramUIModel d=(IActivityDiagramUIModel)dm.createDiagram(IDiagramTypeConstants.DIAGRAM_TYPE_ACTIVITY_DIAGRAM);setup(d,spec);d.setShowDiagramFrame(false);d.setShowActionCallBehaviorOption(IActivityDiagramUIModel.ALWAYS_HIDE);d.setControlFlowDisplayOption(IActivityDiagramUIModel.CONTROL_FLOW_DISPLAY_OPTION_SOLID_LINE);
        IActivity activity=f.createActivity();activity.setName(spec.getAttribute("name"));activity.setActivityDiagramId(d.getId());activity.setPrecondition("SUBMITTED; authorized guardian");activity.setPostcondition("APPROVED or DRAFT; audit and outbox atomic; notification after COMMIT");tag(activity,key+":activity");d.setDefaultPackage(activity);
        IActivitySwimlane2 swim=f.createActivitySwimlane2();activity.addChild(swim);swim.setName("Ответственность");IActivitySwimlane2NewUIModel ss=(IActivitySwimlane2NewUIModel)dm.createDiagramElement(d,swim);ss.setBounds(60,150,n(spec,"width")-120,n(spec,"height")-440);ss.setCoverConnector(false);
        Map<String,IActivityPartition> parts=new LinkedHashMap<>();Map<String,IActivitySwimlane2CompartmentUIModel> cells=new LinkedHashMap<>();java.util.List<String> headers=new ArrayList<>(),compartments=new ArrayList<>();
        for(Element lane:kids(spec,"lane")){
            String lid=lane.getAttribute("id");IActivityPartition p=f.createActivityPartition();p.setName(lane.getAttribute("name"));swim.addVerticalPartition(p);swim.addChild(p);tag(p,key+":lane:"+lid);if(packages.containsKey(lid))p.setRepresents(packages.get(lid));
            IActivityPartitionHeaderUIModel h=(IActivityPartitionHeaderUIModel)dm.createDiagramElement(d,p);h.setHorizontal(false);h.setSwimlane(ss);ss.addChild(h);style(h,BLUE,18);h.setBounds(n(lane,"x"),150,n(lane,"width"),60);h.resetCaption();h.getCaptionUIModel().setVisible(true);h.setBounds(n(lane,"x"),150,n(lane,"width"),60);
            IActivitySwimlane2CompartmentUIModel cell=(IActivitySwimlane2CompartmentUIModel)dm.createDiagramElement(d,IShapeTypeConstants.SHAPE_TYPE_ACTIVITY_SWIMLANE2_COMPARTMENT);cell.setVerticalPartitionId(h.getId());ss.addChild(cell);style(cell,Color.WHITE,14);cell.setBounds(n(lane,"x"),210,n(lane,"width"),n(spec,"height")-500);cell.setCoverConnector(false);
            headers.add(h.getId());compartments.add(cell.getId());parts.put(lid,p);cells.put(lid,cell);
        }
        ss.setVerticalPartitionIds(headers.toArray(new String[0]));ss.setHorizontalPartitionIds(new String[0]);ss.setCompartmentIds(compartments.toArray(new String[0]));
        Map<String,IModelElement> models=new LinkedHashMap<>();Map<String,IShapeUIModel> shapes=new LinkedHashMap<>();
        for(Element ns:kids(spec,"node")){
            String kind=ns.getAttribute("kind");IModelElement m;
            switch(kind){case "initial":m=f.createInitialNode();break;case "final":m=f.createFlowFinalNode();break;case "decision":m=f.createDecisionNode();break;case "merge":m=f.createMergeNode();break;case "fork":m=f.createForkNode();break;default:m=f.createActivityAction();}
            m.setName(ns.getAttribute("name"));tag(m,key+":"+ns.getAttribute("id"));swim.addChild(m);parts.get(ns.getAttribute("lane")).addContainedElement(m);
            if(!ns.getAttribute("op").isEmpty()){ICallOperationAction call=f.createCallOperationAction();call.setOperation(op(ns.getAttribute("op")));((IActivityAction)m).setActionType(call);}
            IShapeUIModel s=(IShapeUIModel)dm.createDiagramElement(d,m);cells.get(ns.getAttribute("lane")).addChild(s);style(s,kind.equals("initial")||kind.equals("fork")?Color.BLACK:kind.equals("action")?BLUE:Color.WHITE,15);bounds(s,ns);s.resetCaption();bounds(s,ns);if(!kind.equals("action")){m.setName("");s.getCaptionUIModel().setVisible(false);}
            models.put(ns.getAttribute("id"),m);shapes.put(ns.getAttribute("id"),s);
        }
        dm.openDiagram(d);for(Element ns:kids(spec,"node"))bounds(shapes.get(ns.getAttribute("id")),ns);
        for(Element es:kids(spec,"edge")){
            IControlFlow flow=f.createControlFlow();flow.setFrom(models.get(es.getAttribute("from")));flow.setTo(models.get(es.getAttribute("to")));flow.setGuard(es.getAttribute("guard"));flow.setName("");tag(flow,es.getAttribute("id"));swim.addChild(flow);
            Point[] ps=points(es.getAttribute("points"));IConnectorUIModel c=connect(d,flow,shapes.get(es.getAttribute("from")),shapes.get(es.getAttribute("to")),ps);label(c,es.getAttribute("guard"),ps);
        }
        banners(d,spec);
    }
    IModelElement participant(IDiagramUIModel d,IFrame frame,Element p,boolean comm){
        IModelElement m;
        if(p.getAttribute("kind").equals("actor")){
            IActor actor=f.createActor();actor.setName(p.getAttribute("name"));tag(actor,d.getDocumentation()+":actor:"+p.getAttribute("id"));
            if(comm){IInteractionActor ia=f.createInteractionActor();ia.setReferencedActor(actor);m=ia;}
            else{IInteractionLifeLine line=f.createInteractionLifeLine();line.setBaseClassifier(actor);m=line;}
        }else{IInteractionLifeLine line=f.createInteractionLifeLine();IClass type=types.get(p.getAttribute("type"));if(type==null&&!p.getAttribute("type").isEmpty())throw new IllegalStateException("Unknown participant type "+p.getAttribute("type"));if(type!=null)line.setBaseClassifier(type);m=line;}
        m.setName(p.getAttribute("name"));frame.addChild(m);tag(m,d.getDocumentation()+":"+p.getAttribute("id"));return m;
    }
    IFrame interaction(IFramedInteractionDiagramUIModel d,Element spec){
        IFrame frame=d.getRootFrame(true);frame.setName(spec.getAttribute("name"));frame.setType(spec.getAttribute("kind").equals("communication")?"communication":"sd");tag(frame,spec.getAttribute("id")+":frame");
        IInteraction interaction=f.createInteraction();interaction.setName(spec.getAttribute("name"));interaction.setDiagramId(d.getId());interaction.setPrecondition(spec.getAttribute("notes"));interaction.setPostcondition(spec.getAttribute("kind").equals("sequence")?"RITUAL_READY or blockers; no invalid transition":"COMPLETED after approval; archive is a separate command");interaction.addChild(frame);tag(interaction,spec.getAttribute("id")+":interaction");return frame;
    }
    void sequence(Element spec){
        String key=spec.getAttribute("id");IInteractionDiagramUIModel d=(IInteractionDiagramUIModel)dm.createDiagram(IDiagramTypeConstants.DIAGRAM_TYPE_INTERACTION_DIAGRAM);setup(d,spec);d.setShowDiagramFrame(true);d.setShowActivations(true);d.setAutoExtendActivations(false);d.setShowSequenceNumbers(false);d.setShowMessagesOperationSignature(false);d.setDisplayLifeLinesAsRobustnessAnalysisIcon(IInteractionDiagramUIModel.DISPLAY_LIFELINE_AS_ROBUSTNESS_ANALYSIS_ICON_NO);
        IFrame frame=interaction(d,spec);Map<String,IModelElement> models=new LinkedHashMap<>();Map<String,IShapeUIModel> shapes=new LinkedHashMap<>();
        for(Element p:kids(spec,"participant")){
            IModelElement m=participant(d,frame,p,false);IInteractionLifeLineUIModel s=(IInteractionLifeLineUIModel)dm.createDiagramElement(d,m);s.setShowClassifier(spec.getAttribute("view").equals("implementation"));style(s,BLUE,16);bounds(s,p);s.resetCaption();bounds(s,p);models.put(p.getAttribute("id"),m);shapes.put(p.getAttribute("id"),s);
            if(p.getAttribute("kind").equals("actor")){
                IShapeUIModel icon=(IShapeUIModel)dm.createDiagramElement(d,((IInteractionLifeLine)m).getBaseClassifierAsModel());s.addChild(icon);style(icon,Color.WHITE,14);icon.setBounds(n(p,"x")+130,n(p,"y")-10,40,60);icon.resetCaption();icon.setBounds(n(p,"x")+130,n(p,"y")-10,40,60);icon.getCaptionUIModel().setVisible(false);
            }
        }
        dm.openDiagram(d);for(Element p:kids(spec,"participant"))bounds(shapes.get(p.getAttribute("id")),p);
        Map<String,IInteractionOperand> operandModels=new LinkedHashMap<>();
        for(Element fs:kids(spec,"fragment")){
            ICombinedFragment fragment=f.createCombinedFragment();fragment.setName(fs.getAttribute("id"));fragment.setInteractionOperator(fs.getAttribute("operator"));frame.addChild(fragment);tag(fragment,key+":"+fs.getAttribute("id"));for(IModelElement life:models.values())fragment.addCoveredLifeLine(life);
            IShapeUIModel shape=(IShapeUIModel)dm.createDiagramElement(d,fragment);style(shape,Color.WHITE,15);bounds(shape,fs);shape.resetCaption();bounds(shape,fs);
            for(Element os:kids(fs,"operand")){IInteractionOperand operand=f.createInteractionOperand();operand.setName(os.getAttribute("id"));fragment.addOperand(operand);fragment.addChild(operand);IInteractionConstraint guard=f.createInteractionConstraint();guard.setConstraint(os.getAttribute("guard"));guard.setName(os.getAttribute("guard"));operand.setGuard(guard);tag(operand,key+":"+os.getAttribute("id"));IShapeUIModel view=(IShapeUIModel)dm.createDiagramElement(d,operand);shape.addChild(view);style(view,Color.WHITE,15);view.setBounds(n(fs,"x"),n(os,"y"),n(fs,"w"),n(os,"h"));operandModels.put(os.getAttribute("id"),operand);}
        }
        Map<String,IMessage> lastCallByPair=new LinkedHashMap<>();
        for(Element ms:kids(spec,"message")){
            String from=ms.getAttribute("from"),to=ms.getAttribute("to");IMessage m=f.createMessage();m.setName(ms.getAttribute("text"));m.setFrom(models.get(from));m.setTo(models.get(to));frame.addChild(m);tag(m,ms.getAttribute("id"));m.setAsynchronous(false);m.setType(IMessage.TYPE_MESSAGE);
            if(!ms.getAttribute("operand").isEmpty())operandModels.get(ms.getAttribute("operand")).addMessage(m);
            if(ms.getAttribute("kind").equals("reply")){m.setActionType(f.createActionTypeReturn());IMessage call=lastCallByPair.get(to+":"+from);if(call!=null){if(call.getReturnMessage()==null)call.setReturnMessage(m);m.setDocumentation("replyTo="+id(call));}}
            else{IActionTypeCall call=f.createActionTypeCall();if(!ms.getAttribute("op").isEmpty()){call.setOperation(op(ms.getAttribute("op")));call.setOperationType(IActionTypeCall.OPERATION_TYPE_OPERATION);}m.setActionType(call);}
            int y=n(ms,"y"),a=shapes.get(from).getX()+shapes.get(from).getWidth()/2,b=shapes.get(to).getX()+shapes.get(to).getWidth()/2;Point[] ps={new Point(a,y),new Point(b,y)};
            IMessageUIModel c=(IMessageUIModel)connect(d,m,shapes.get(from),shapes.get(to),ps);c.setBackground(INK);c.setShowMessageOperationSignature(IMessageUIModel.SHOW_MSG_OPERATION_SIGNATURE_HIDE);
            ICaptionUIModel cap=c.getCaptionUIModel();int w=Math.max(360,ms.getAttribute("text").length()*8+55);w=Math.min(n(spec,"width")-160,w);cap.setBounds(Math.max(50,(a+b-w)/2),y-50,w,43);cap.setVisible(true);
            if(!ms.getAttribute("kind").equals("reply")&&!models.get(to).getModelType().equals("Actor")){
                IInteractionLifeLine life=(IInteractionLifeLine)models.get(to);IActivation activation=f.createActivation();activation.setName("execution");life.addActivation(activation);life.addChild(activation);tag(activation,ms.getAttribute("id")+":activation");IShapeUIModel bar=(IShapeUIModel)dm.createDiagramElement(d,activation);shapes.get(to).addChild(bar);style(bar,BLUE,12);bar.setBounds(b-4,y,8,42);m.setToActivation(activation);
            }
            if(!ms.getAttribute("kind").equals("reply"))lastCallByPair.put(from+":"+to,m);
        }
        banners(d,spec);
    }
    void communication(Element spec){
        String key=spec.getAttribute("id");ICommunicationDiagramUIModel d=(ICommunicationDiagramUIModel)dm.createDiagram(IDiagramTypeConstants.DIAGRAM_TYPE_COMMUNICATION_DIAGRAM);setup(d,spec);d.setShowSequenceNumbers(true);d.setCreateOneMessagePerDirection(false);d.setShowMessagesOperationSignature(false);d.setInteractionLifeLinePresentationOption(IFramedInteractionDiagramUIModel.ILLP_UNDERLINES_WITH_CLASSIFIERS);
        IFrame frame=interaction(d,spec);Map<String,IModelElement> models=new LinkedHashMap<>();Map<String,IShapeUIModel> shapes=new LinkedHashMap<>();
        for(Element p:kids(spec,"node")){
            IModelElement m=participant(d,frame,p,true);IShapeUIModel s=(IShapeUIModel)dm.createDiagramElement(d,m);style(s,BLUE,17);bounds(s,p);s.resetCaption();bounds(s,p);models.put(p.getAttribute("id"),m);shapes.put(p.getAttribute("id"),s);
        }
        dm.openDiagram(d);for(Element p:kids(spec,"node"))bounds(shapes.get(p.getAttribute("id")),p);
        Map<String,IInteractionLifeLineLink> links=new LinkedHashMap<>();Map<String,IConnectorUIModel> cs=new LinkedHashMap<>();
        for(Element e:kids(spec,"edge")){
            IInteractionLifeLineLink link=f.createInteractionLifeLineLink();link.setName("");link.setFrom(models.get(e.getAttribute("from")));link.setTo(models.get(e.getAttribute("to")));frame.addChild(link);tag(link,e.getAttribute("id"));
            IConnectorUIModel c=connect(d,link,shapes.get(e.getAttribute("from")),shapes.get(e.getAttribute("to")),points(e.getAttribute("points")));c.setRequestRebuild(false);c.setRequestRebuildFromEnd(false);c.setRequestRebuildToEnd(false);links.put(e.getAttribute("id"),link);cs.put(e.getAttribute("id"),c);
        }
        for(Element ms:kids(spec,"message")){
            IInteractionLifeLineLink link=links.get(ms.getAttribute("link"));boolean reverse=!link.getFrom().getId().equals(models.get(ms.getAttribute("from")).getId());
            IShapeUIModel s=(IShapeUIModel)dm.createDiagramElement(d,reverse?IShapeTypeConstants.SHAPE_TYPE_COMMUNICATION_REVERSE_MESSAGE:IShapeTypeConstants.SHAPE_TYPE_COMMUNICATION_MESSAGE);IMessage m=(IMessage)s.getModelElement();m.setName(ms.getAttribute("text"));m.setSequenceNumber(ms.getAttribute("number"));m.setFrom(models.get(ms.getAttribute("from")));m.setTo(models.get(ms.getAttribute("to")));m.setType(IMessage.TYPE_MESSAGE);m.setAsynchronous(false);tag(m,ms.getAttribute("id"));
            IActionTypeCall call=f.createActionTypeCall();if(!ms.getAttribute("op").isEmpty()){call.setOperation(op(ms.getAttribute("op")));call.setOperationType(IActionTypeCall.OPERATION_TYPE_OPERATION);}m.setActionType(call);link.addMessage(m);cs.get(ms.getAttribute("link")).addChild(s);m.setFrom(models.get(ms.getAttribute("from")));m.setTo(models.get(ms.getAttribute("to")));
            style(s,INK,15);s.setBackground(INK);bounds(s,ms);s.resetCaption();bounds(s,ms);finalMessageBounds.put(s,ms);s.getCaptionUIModel().setSide(ICaptionUIModel.SIDE_NONE);s.getCaptionUIModel().setBounds(n(ms,"x"),n(ms,"y"),n(ms,"w"),n(ms,"h")-10);
        }
        banners(d,spec);
    }
    void linkDetails(Document doc){
        for(Element spec:kids(doc.getDocumentElement(),"diagram")){
            IDiagramUIModel d=diagramById.get(spec.getAttribute("id"));
            for(Element ns:kids(spec,"node"))if(spec.getAttribute("kind").equals("activity")&&!ns.getAttribute("detail").isEmpty())for(IDiagramElement item:d.toDiagramElementArray()){
                if(id(item.getModelElement()).equals(spec.getAttribute("id")+":"+ns.getAttribute("id"))){IReference ref=f.createReference();ref.setName(ns.getAttribute("detail"));ref.setType(IReference.TYPE_DIAGRAM);ref.setUrlAsDiagram(diagramById.get(ns.getAttribute("detail")));((IActivityAction)item.getModelElement()).addReference(ref);}
            }
            for(Element rs:kids(spec,"ref")){
                IInteractionDiagramUIModel sequence=(IInteractionDiagramUIModel)d;IInteractionDiagramUIModel target=(IInteractionDiagramUIModel)diagramById.get(rs.getAttribute("target"));IInteractionOccurrence ref=f.createInteractionOccurrence();ref.setName(rs.getAttribute("target"));ref.setRefersTo(target.getRootFrame(true));sequence.getRootFrame(true).addChild(ref);tag(ref,spec.getAttribute("id")+":ref:"+rs.getAttribute("target"));
                for(String covered:rs.getAttribute("covered").split(","))for(IDiagramElement item:d.toDiagramElementArray())if(id(item.getModelElement()).equals(spec.getAttribute("id")+":"+covered))ref.addCoveredLifeLine(item.getModelElement());
                IInteractionOccurrenceUIModel shape=(IInteractionOccurrenceUIModel)dm.createDiagramElement(d,ref);shape.setShowPreview(false);style(shape,new Color(235,249,232),17);bounds(shape,rs);shape.resetCaption();bounds(shape,rs);
            }
        }
        IClass reports=types.get("implementation:SeasonReportService");IDiagramUIModel snapshot=diagramById.get("06-I-UC5-snapshot");if(reports!=null&&snapshot!=null){IReference ref=f.createReference();ref.setName("Snapshot source reads");ref.setType(IReference.TYPE_DIAGRAM);ref.setUrlAsDiagram(snapshot);reports.addReference(ref);}
    }
    static Element add(Document doc,Element p,String tag,String... attrs){Element e=doc.createElement(tag);p.appendChild(e);for(int i=0;i<attrs.length;i+=2)e.setAttribute(attrs[i],attrs[i+1]);return e;}
    static String rect(IDiagramElement e){return e.getX()+","+e.getY()+","+e.getWidth()+","+e.getHeight();}
    void inspect(File out)throws Exception {
        Document doc=DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument();Element all=doc.createElement("native-project");doc.appendChild(all);
        IProject project=app.getProjectManager().getProject();all.setAttribute("name",project.getName());
        for(IModelElement m:project.toAllLevelModelElementArray()){
            if(m instanceof IPackage)add(doc,all,"package","id",id(m),"name",m.getName());
            if(m instanceof IClass){IClass c=(IClass)m;Element ce=add(doc,all,"classifier","id",id(m),"name",m.getName(),"package",id(m.getParent()));for(IAttribute a:c.toAttributeArray())add(doc,ce,"attribute","name",a.getName(),"type",a.getTypeAsString(),"visibility",a.getVisibility());for(IOperation o:c.toOperationArray()){Element oe=add(doc,ce,"operation","id",id(o),"name",o.getName(),"returns",o.getReturnTypeAsString());for(IParameter p:o.toParameterArray())add(doc,oe,"parameter","name",p.getName(),"type",p.getTypeAsString());}}
            if(m instanceof IDBTable){IDBTable t=(IDBTable)m;Element te=add(doc,all,"table","id",id(t),"name",t.getName());for(IDBColumn c:t.toDBColumnArray())add(doc,te,"column","name",c.getName(),"type",c.getTypeName(),"renderedType",c.getTypeInText(),"userType",c.getUserType(),"nullable",String.valueOf(c.isNullable()),"pk",String.valueOf(c.isPrimaryKey()),"foreignKeys",String.valueOf(c.foreignKeyConstraintCount()));}
            if(m instanceof IActivityPartition){IActivityPartition p=(IActivityPartition)m;add(doc,all,"partition","id",id(p),"name",p.getName(),"represents",id(p.getRepresents()),"contained",String.valueOf(p.containedElementCount()));}
        }
        File previews=new File(out,"previews");previews.mkdirs();
        for(IDiagramUIModel d:project.toDiagramArray()){
            d.setZoomRatio(1.0);dm.openDiagram(d);String key=d.getDocumentation();Element de=add(doc,all,"diagram","id",key,"name",d.getName(),"type",d.getType());
            for(IDiagramElement item:d.toDiagramElementArray()){
                IModelElement m=item.getModelElement();if(m==null)continue;
                if(item instanceof IConnectorUIModel){IConnectorUIModel c=(IConnectorUIModel)item;IRelationship r=(IRelationship)m;ICaptionUIModel cap=c.getCaptionUIModel();Element ce=add(doc,de,"edge","id",id(m),"name",m.getName(),"type",m.getModelType(),"from",id(r.getFrom()),"to",id(r.getTo()),"fromShape",id(c.getFromShape().getModelElement()),"toShape",id(c.getToShape().getModelElement()),"captionSide",String.valueOf(cap.getSide()),"captionVisible",String.valueOf(cap.isVisible()),"caption",cap.getX()+","+cap.getY()+","+cap.getWidth()+","+cap.getHeight(),"bounds",rect(c));StringJoiner ps=new StringJoiner(";");for(Point p:c.getPoints())ps.add(p.x+","+p.y);ce.setAttribute("points",ps.toString());
                    if(r instanceof IDBForeignKey){StringJoiner pairs=new StringJoiner(";");for(IDBColumn col:((IDBTable)r.getTo()).toDBColumnArray())for(IDBForeignKeyConstraint constraint:col.toForeignKeyConstraintArray())if(constraint.getForeignKey()!=null&&constraint.getForeignKey().getId().equals(r.getId()))pairs.add(constraint.getRefColumn().getName()+":"+col.getName());ce.setAttribute("columnPairs",pairs.toString());}
                    if(m instanceof IMessage){IMessage msg=(IMessage)m;IModelElement action=msg.getActionType();ce.setAttribute("actionType",action==null?"":action.getModelType());ce.setAttribute("operation",action instanceof IActionTypeCall?id(((IActionTypeCall)action).getOperation()):"");ce.setAttribute("replyTo",m.getDocumentation()==null?"":m.getDocumentation());}
                }
                else if(item instanceof IShapeUIModel){IShapeUIModel s=(IShapeUIModel)item;Element se=add(doc,de,"shape","id",id(m),"name",m.getName(),"type",m.getModelType(),"bounds",rect(s),"documentation",m.getDocumentation()==null?"":m.getDocumentation(),"shapeParent",s.getParent()==null?"":id(s.getParent().getModelElement()));
                    if(m instanceof IActivityAction){IModelElement action=((IActivityAction)m).getActionType();se.setAttribute("operation",action instanceof ICallOperationAction?id(((ICallOperationAction)action).getOperation()):"");}
                    if(m instanceof IInteractionLifeLine)se.setAttribute("classifier",id(((IInteractionLifeLine)m).getBaseClassifierAsModel()));
                    if(m instanceof IMessage){IMessage msg=(IMessage)m;se.setAttribute("from",id(msg.getFrom()));se.setAttribute("to",id(msg.getTo()));se.setAttribute("number",msg.getSequenceNumber());se.setAttribute("operation",msg.getActionType() instanceof IActionTypeCall?id(((IActionTypeCall)msg.getActionType()).getOperation()):"");}
                    if(m instanceof IInteractionOccurrence)se.setAttribute("refersTo",id(((IInteractionOccurrence)m).getRefersTo()));
                    if(m instanceof IInteractionOperand){IMessage[] messages=((IInteractionOperand)m).toMessageArray();StringJoiner members=new StringJoiner(",");if(messages!=null)for(IMessage msg:messages)members.add(id(msg));se.setAttribute("messages",members.toString());}
                    if(m instanceof IActivityAction){StringJoiner refs=new StringJoiner(",");IReference[] links=((IActivityAction)m).toReferenceArray();if(links!=null)for(IReference ref:links)if(ref.getUrlAsDiagram()!=null)refs.add(ref.getUrlAsDiagram().getDocumentation());se.setAttribute("references",refs.toString());}
                }
            }
            app.getModelConvertionManager().exportDiagramAsImage(d,new File(previews,key+".svg"),ModelConvertionManager.IMAGE_TYPE_SVG);
            ExportDiagramAsImageOption options=new ExportDiagramAsImageOption(ExportDiagramAsImageOption.IMAGE_TYPE_PNG);options.setScale(0.7f);options.setMaxSize(new Dimension(5500,5500));options.setTextAntiAliasing(true);app.getModelConvertionManager().exportDiagramAsImage(d,new File(previews,key+".png"),options);
            System.out.println("REOPENED_EXPORT "+key);
        }
        Transformer tr=TransformerFactory.newInstance().newTransformer();tr.setOutputProperty(OutputKeys.INDENT,"yes");tr.setOutputProperty(OutputKeys.ENCODING,"UTF-8");tr.transform(new DOMSource(doc),new StreamResult(new File(out,"native-reopened.xml")));
    }
}
