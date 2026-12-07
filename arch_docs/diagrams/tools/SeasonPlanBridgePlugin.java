import com.vp.plugin.*;
import com.vp.plugin.diagram.*;
import com.vp.plugin.model.*;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Point;
import java.awt.Rectangle;
import java.io.File;
import java.nio.file.Files;
import java.util.*;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.*;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import org.w3c.dom.*;

/** CLI-only Open API operations. The PowerShell bridge supplies disposable paths. */
public class SeasonPlanBridgePlugin extends SeasonPlanDiagramPlugin {
    private static final String DEPLOYMENT = IDiagramTypeConstants.DIAGRAM_TYPE_DEPLOYMENT_DIAGRAM;

    @Override public void invoke(String[] raw) {
        if (raw.length != 1) throw new IllegalArgumentException("Expected one bridge argument token");
        String[] args = new String(Base64.getDecoder().decode(raw[0]), java.nio.charset.StandardCharsets.UTF_8).split("\\|", -1);
        if (args.length != 3) throw new IllegalArgumentException("Expected operation|argument|stage directory");
        if (args[0].equals("generate")) { super.invoke(args); return; }
        File output = new File(args[2]);
        try {
            switch (args[0]) {
                case "inventory":
                    String focusName = args[1].isEmpty() ? null : Files.readString(new File(args[1]).toPath());
                    edt(() -> inventory(output, focusName == null ? null : diagramNamed(focusName), null));
                    break;
                case "verify-generate": {
                    Document spec = readSpec(new File(args[1]), "project");
                    edt(() -> {
                        List<Element> expected = projectDiagrams(spec);
                        IDiagramUIModel[] actual = project().toDiagramArray();
                        require(expected.size() == actual.length, "Generated diagram count does not match spec");
                        for (Element d : expected) require(Arrays.stream(actual).anyMatch(a ->
                            d.getAttribute("id").equals(a.getDocumentation()) && d.getAttribute("name").equals(a.getName())),
                            "Generated diagram missing: " + d.getAttribute("id"));
                        inventory(output, null, null);
                    });
                    break;
                }
                case "append-deployment": {
                    Element spec = deploymentSpec(args[1]);
                    edt(() -> appendDeployment(spec));
                    edt(() -> {}); // Drain queued native updates before saving.
                    edt(() -> require(app.getProjectManager().saveProjectAs(new File(output, "SeasonPlan-with-deployment.vpp")), "Native save failed"));
                    break;
                }
                case "verify-deployment": {
                    Element spec = deploymentSpec(args[1]);
                    edt(() -> inventory(output, diagramNamed(spec.getAttribute("name")), spec));
                    break;
                }
                default: throw new IllegalArgumentException("Unknown bridge operation: " + args[0]);
            }
            Files.writeString(new File(output, args[0] + "-success.txt").toPath(), "OK\n");
        } catch (Throwable ex) {
            ex.printStackTrace();
            try { Files.writeString(new File(output, "failure.txt").toPath(), ex.toString()); }
            catch (Exception writeFailure) { ex.addSuppressed(writeFailure); }
            throw new IllegalStateException(ex);
        }
    }

    private IProject project() { return app.getProjectManager().getProject(); }
    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalArgumentException(message);
    }
    private IDiagramUIModel diagramNamed(String name) {
        IDiagramUIModel match = null;
        for (IDiagramUIModel d : project().toDiagramArray()) if (name.equals(d.getName())) {
            require(match == null, "Ambiguous diagram name: " + name);
            match = d;
        }
        require(match != null, "Diagram not found: " + name);
        return match;
    }
    private static String text(Element e, String key) {
        String value = e.getAttribute(key);
        require(!value.isBlank(), "Missing " + key + " on " + e.getTagName() + " " + e.getAttribute("id"));
        return value;
    }
    private static Rectangle box(Element e) { return new Rectangle(n(e,"x"), n(e,"y"), n(e,"w"), n(e,"h")); }
    private static boolean onPerimeter(Rectangle b, Point p) {
        return (p.y >= b.y && p.y <= b.y + b.height && (p.x == b.x || p.x == b.x + b.width))
            || (p.x >= b.x && p.x <= b.x + b.width && (p.y == b.y || p.y == b.y + b.height));
    }
    private static String documentation(Element e) {
        return e.getAttribute("type").equals("NOTE") ? e.getAttribute("name") : e.getAttribute("documentation");
    }
    private Element deploymentSpec(String path) throws Exception {
        Element spec = readSpec(new File(path), "deployment").getDocumentElement();
        text(spec, "id"); text(spec, "name");
        Map<String,Element> elements = new LinkedHashMap<>();
        Set<String> ids = new HashSet<>();
        for (Node node = spec.getFirstChild(); node != null; node = node.getNextSibling()) if (node instanceof Element) {
            String kind = ((Element)node).getTagName();
            require(kind.equals("element") || kind.equals("path"), "Unexpected deployment XML element: " + kind);
        }
        for (Element e : kids(spec, "element")) {
            String key = text(e,"id"), type = text(e,"type"), parent = e.getAttribute("parent");
            require(!key.startsWith("deploy:") && ids.add(key), "Duplicate or reserved deployment ID: " + key);
            require(Set.of("Node", "Artifact", "DeploymentSpecification", "NOTE").contains(type), "Unknown deployment family: " + type);
            text(e,"name");
            Rectangle b = box(e);
            require(b.x >= 0 && b.y >= 0 && b.width > 0 && b.height > 0, "Invalid shape bounds: " + key);
            if (!parent.isEmpty()) require(isNode(elements.get(parent)) && box(elements.get(parent)).contains(b),
                "Containing Node must precede child and enclose it: " + key);
            else require(type.equals("Node") || type.equals("NOTE"), "Artifact or specification needs a Node parent: " + key);
            for (Element sibling : elements.values()) if (parent.equals(sibling.getAttribute("parent")))
                require(!box(sibling).intersects(b), "Sibling shapes overlap: " + key + " and " + sibling.getAttribute("id"));
            elements.put(key,e);
        }
        require(elements.values().stream().anyMatch(SeasonPlanBridgePlugin::isNode), "Deployment needs at least one Node");
        for (Element p : kids(spec,"path")) {
            String key = text(p,"id");
            require(!key.startsWith("deploy:") && ids.add(key), "Duplicate or reserved deployment ID: " + key);
            Element from = elements.get(text(p,"from")), to = elements.get(text(p,"to"));
            require(isNode(from) && isNode(to) && from != to, "Path must join distinct Nodes: " + key);
            text(p,"name");
            Point[] route = points(text(p,"points"));
            require(route.length >= 2 && onPerimeter(box(from),route[0]) && onPerimeter(box(to),route[route.length-1]), "Path ends must touch Node bounds: " + key);
            for (int i=1;i<route.length;i++) require(!route[i].equals(route[i-1]) && (route[i].x==route[i-1].x || route[i].y==route[i-1].y), "Expected nonzero orthogonal segment: " + key);
            captionBounds(p);
        }
        return spec;
    }
    private static boolean isNode(Element e) { return e != null && e.getAttribute("type").equals("Node"); }
    private static Rectangle captionBounds(Element p) {
        int[] values = Arrays.stream(text(p,"caption").split(",",-1)).mapToInt(Integer::parseInt).toArray();
        require(values.length==4 && values[2]>0 && values[3]>0, "Invalid path caption: " + p.getAttribute("id"));
        return new Rectangle(values[0],values[1],values[2],values[3]);
    }

    private void appendDeployment(Element spec) {
        for (IDiagramUIModel d : project().toDiagramArray()) {
            require(!DEPLOYMENT.equals(d.getType()), "Deployment diagram already exists: " + d.getName());
            require(!spec.getAttribute("name").equals(d.getName()), "Diagram name already exists: " + d.getName());
        }
        IPackage owner = f.createPackage();
        owner.setName("Deployment view");
        IDeploymentDiagramUIModel d = (IDeploymentDiagramUIModel) dm.createDiagram(DEPLOYMENT);
        setup(d,spec);
        d.setDefaultPackage(owner);
        d.setShowNodeAttributes(false); d.setShowNodeOperations(false); d.setShowStereotypes(true);
        Map<String,IShapeUIModel> shapes = new LinkedHashMap<>();
        for (Element e : kids(spec,"element")) {
            String key = e.getAttribute("id"), type = e.getAttribute("type"), name = e.getAttribute("name");
            IModelElement model;
            IShapeUIModel shape;
            if (type.equals("NOTE")) {
                Rectangle b = box(e);
                shape = note(d,key,name,b.x,b.y,b.width,b.height,e.hasAttribute("font") ? n(e,"font") : 15);
                model = shape.getModelElement();
                model.setDocumentation(name);
            } else {
                if (type.equals("Node")) {
                    INode node = f.createNode(); model = node;
                    if (!e.getAttribute("stereotype").isEmpty()) node.addStereotype(e.getAttribute("stereotype"));
                } else if (type.equals("Artifact")) {
                    IArtifact artifact = f.createArtifact(); model = artifact;
                    artifact.setFileName(name);
                } else model = f.createDeploymentSpecification();
                model.setName(name); model.setDocumentation(documentation(e)); tag(model,key);
                shape = (IShapeUIModel) dm.createDiagramElement(d,model);
                Color fill = type.equals("Node") ? BLUE : type.equals("DeploymentSpecification") ? new Color(255,244,218) : Color.WHITE;
                style(shape,fill,type.equals("Node") ? 19 : 16);
                shape.setModelElementNameAlignment(IShapeUIModel.MODEL_ELEMENT_NAME_ALIGNMENT_ALIGN_TOP_MIDDLE);
            }
            IShapeUIModel parent = shapes.get(e.getAttribute("parent"));
            if (parent == null) owner.addChild(model);
            else {
                INode node = (INode) parent.getModelElement();
                if (model instanceof INode) node.addNode((INode)model);
                else if (model instanceof IArtifact) node.addArtifact((IArtifact)model);
                else if (model instanceof IDeploymentSpecification) node.addDeploymentSpecification((IDeploymentSpecification)model);
                else node.addChild(model);
                parent.addChild(shape);
                if (model instanceof IArtifact || model instanceof IDeploymentSpecification) {
                    // VP 18.1 stores Deployment target -> artifact. The view uses nested notation.
                    IDeployment deployment = f.createDeployment();
                    deployment.setFrom(node); deployment.setTo(model); tag(deployment,"deploy:" + key); owner.addChild(deployment);
                }
            }
            bounds(shape,e); shape.resetCaption(); bounds(shape,e);
            shapes.put(key,shape);
        }
        dm.openDiagram(d);
        for (Element e : kids(spec,"element")) bounds(shapes.get(e.getAttribute("id")),e);
        for (Element p : kids(spec,"path")) {
            IShapeUIModel from = shapes.get(p.getAttribute("from")), to = shapes.get(p.getAttribute("to"));
            IAssociation association = f.createAssociation();
            association.setFrom(from.getModelElement()); association.setTo(to.getModelElement());
            ((IAssociationEnd)association.getFromEnd()).setNavigable(IAssociationEnd.NAVIGABLE_UNSPECIFIED);
            ((IAssociationEnd)association.getToEnd()).setNavigable(IAssociationEnd.NAVIGABLE_UNSPECIFIED);
            association.setName(p.getAttribute("name")); association.setDocumentation(p.getAttribute("documentation"));
            tag(association,p.getAttribute("id")); owner.addChild(association);
            IConnectorUIModel c = connect(d,association,from,to,points(p.getAttribute("points")));
            c.setRequestRebuild(false); c.setRequestRebuildFromEnd(false); c.setRequestRebuildToEnd(false);
            Rectangle cap = captionBounds(p);
            c.getCaptionUIModel().setBounds(cap.x,cap.y,cap.width,cap.height);
        }
        d.modified();
    }

    private void inventory(File output, IDiagramUIModel focus, Element expectedDeployment) throws Exception {
        Document doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument();
        Element root = doc.createElement("native-project"); doc.appendChild(root);
        root.setAttribute("name", project().getName());
        IDiagramUIModel[] diagrams = project().toDiagramArray();
        Arrays.sort(diagrams, Comparator.comparing(IDiagramUIModel::getId));
        for (IDiagramUIModel d : diagrams) add(doc,root,"diagram","id",d.getId(),"name",d.getName(),"type",d.getType(),
            "elements",String.valueOf(d.diagramElementCount()));
        if (focus != null) {
            Element details = add(doc,root,"focus","id",focus.getId());
            focus.setZoomRatio(1.0); dm.openDiagram(focus);
            Map<String,IDiagramElement> sourceItems = new LinkedHashMap<>();
            for (IDiagramElement item : focus.toDiagramElementArray()) {
                IModelElement m = item.getModelElement();
                if (m == null) continue;
                String key = id(m);
                if (!key.isEmpty()) sourceItems.put(key,item);
                Element e = add(doc,details,item instanceof IConnectorUIModel ? "edge" : "shape", "id",item.getId(),
                    "sourceId",key,"modelId",m.getId(),"name",m.getName(),"type",m.getModelType(),"bounds",rect(item),
                    "modelParent",modelId(m.getParent()),"shapeParent",item instanceof IShapeUIModel ? shapeId(((IShapeUIModel)item).getParent()) : "",
                    "documentation",m.getDocumentation());
                if (m instanceof INode) e.setAttribute("stereotypes",String.join(",", ((INode)m).toStereotypeArray()));
                if (item instanceof IConnectorUIModel) {
                    IConnectorUIModel c = (IConnectorUIModel)item;
                    if (m instanceof IRelationship) {
                        e.setAttribute("fromModel",modelId(((IRelationship)m).getFrom()));
                        e.setAttribute("toModel",modelId(((IRelationship)m).getTo()));
                    }
                    e.setAttribute("fromShape",shapeId(c.getFromShape())); e.setAttribute("toShape",shapeId(c.getToShape()));
                    StringJoiner points = new StringJoiner(";");
                    for (Point p : c.getPoints()) points.add(p.x+","+p.y);
                    e.setAttribute("points",points.toString());
                    ICaptionUIModel cap = c.getCaptionUIModel();
                    e.setAttribute("captionSide",String.valueOf(cap.getSide()));
                    e.setAttribute("caption",cap.getX()+","+cap.getY()+","+cap.getWidth()+","+cap.getHeight());
                }
            }
            if (expectedDeployment != null) verifyDeployment(focus,expectedDeployment,sourceItems,doc,details);
            app.getModelConvertionManager().exportDiagramAsImage(focus,new File(output,"focus.svg"),ModelConvertionManager.IMAGE_TYPE_SVG);
            ExportDiagramAsImageOption options = new ExportDiagramAsImageOption(ExportDiagramAsImageOption.IMAGE_TYPE_PNG);
            options.setScale(1.0f); options.setMaxSize(new Dimension(5500,5500)); options.setTextAntiAliasing(true);
            app.getModelConvertionManager().exportDiagramAsImage(focus,new File(output,"focus.png"),options);
        }
        Transformer writer = TransformerFactory.newDefaultInstance().newTransformer();
        writer.setOutputProperty(OutputKeys.INDENT,"yes"); writer.setOutputProperty(OutputKeys.ENCODING,"UTF-8");
        try (java.io.OutputStream stream = Files.newOutputStream(new File(output,"inventory.xml").toPath())) {
            writer.transform(new DOMSource(doc),new StreamResult(stream));
        }
    }
    private static String modelId(IModelElement m) { return m == null ? "" : m.getId(); }
    private static String shapeId(IDiagramElement s) { return s == null ? "" : s.getId(); }
    private void verifyDeployment(IDiagramUIModel d, Element spec, Map<String,IDiagramElement> items, Document doc, Element details) {
        require(DEPLOYMENT.equals(d.getType()) && spec.getAttribute("id").equals(d.getDocumentation()), "Wrong native deployment diagram");
        IModelElement owner = ((IDeploymentDiagramUIModel)d).getDefaultPackage();
        require(owner instanceof IPackage, "Deployment package missing");
        List<Element> elements=kids(spec,"element"), paths=kids(spec,"path");
        require(items.size()==elements.size()+paths.size(), "Unexpected deployment element count");
        // VP registers relationship models separately, even when assigned to a package.
        Set<String> deploymentTargets=new HashSet<>();
        for (IDiagramElement i : items.values()) deploymentTargets.add(modelId(i.getModelElement()));
        Map<String,IDeployment> deployments=new HashMap<>();
        for (IModelElement m : project().toAllLevelModelElementArray()) if (m instanceof IDeployment) {
            IDeployment deployment=(IDeployment)m;
            if (deploymentTargets.contains(modelId(deployment.getTo()))) deployments.put(modelId(deployment.getTo()),deployment);
        }
        int expectedDeployments=0;
        for (Element e : elements) {
            String key=e.getAttribute("id"), type=e.getAttribute("type");
            require(items.get(key) instanceof IShapeUIModel, "Missing deployment shape: " + key);
            IShapeUIModel s=(IShapeUIModel)items.get(key);
            IModelElement m=s.getModelElement();
            require(type.equals(m.getModelType()) && e.getAttribute("name").equals(m.getName()), "Wrong deployment model: " + key);
            Rectangle b=box(e);
            require(rect(s).equals(b.x+","+b.y+","+b.width+","+b.height), "Deployment bounds changed: " + key + " = " + rect(s));
            IDiagramElement parent=items.get(e.getAttribute("parent"));
            IModelElement modelParent=parent==null ? owner : parent.getModelElement();
            require(shapeId(parent).equals(shapeId(s.getParent())) && modelId(modelParent).equals(modelId(m.getParent())), "Deployment containment changed: " + key);
            if (m instanceof INode && !e.getAttribute("stereotype").isEmpty()) require(Arrays.asList(((INode)m).toStereotypeArray()).contains(e.getAttribute("stereotype")), "Missing Node stereotype: " + key);
            if (type.equals("NOTE")) require(m.getDocumentation()!=null && !m.getDocumentation().isBlank(), "Missing native note text: " + key);
            if (m instanceof IArtifact || m instanceof IDeploymentSpecification) {
                expectedDeployments++;
                IDeployment deployment=deployments.get(m.getId());
                require(deployment!=null && modelId(modelParent).equals(modelId(deployment.getFrom())), "Missing deployment relationship: " + key);
                add(doc,details,"deployment","id",deployment.getId(),"targetModel",modelId(modelParent),"artifactModel",m.getId());
            }
        }
        require(deployments.size()==expectedDeployments, "Unexpected native Deployment relationships");
        for (Element p : paths) {
            String key=p.getAttribute("id");
            require(items.get(key) instanceof IConnectorUIModel, "Missing communication path: " + key);
            IConnectorUIModel c=(IConnectorUIModel)items.get(key);
            IDiagramElement from=items.get(p.getAttribute("from")), to=items.get(p.getAttribute("to"));
            require(c.getModelElement() instanceof IAssociation, "Path is not a native association: " + key);
            IAssociation a=(IAssociation)c.getModelElement();
            require(shapeId(from).equals(shapeId(c.getFromShape())) && shapeId(to).equals(shapeId(c.getToShape()))
                && modelId(from.getModelElement()).equals(modelId(a.getFrom())) && modelId(to.getModelElement()).equals(modelId(a.getTo())), "Wrong path endpoints: " + key);
            Point[] route=c.getPoints();
            for (Point point : route) require(point != null, "Invalid path point: " + key);
            require(Arrays.equals(points(p.getAttribute("points")),route), "Path route changed: " + key + " = " + Arrays.toString(route));
            require(p.getAttribute("name").equals(a.getName()) && c.getCaptionUIModel().isVisible()
                && c.getCaptionUIModel().getSide()==ICaptionUIModel.SIDE_NONE, "Path caption changed: " + key);
        }
    }
}
