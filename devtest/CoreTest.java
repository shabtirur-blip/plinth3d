import com.shabeebsara.plinth.geom.*;
import com.shabeebsara.plinth.model.*;
import com.shabeebsara.plinth.edit.*;
import java.util.*;

public class CoreTest {
    static void check(boolean c, String m) { if (!c) throw new AssertionError(m); System.out.println("ok " + m); }
    static List<Edge> rect(Mesh m, double x0, double y0, double x1, double y1) {
        Vec3 a = new Vec3(x0,y0,0), b = new Vec3(x1,y0,0), c = new Vec3(x1,y1,0), d = new Vec3(x0,y1,0);
        return Arrays.asList(m.edge(a,b), m.edge(b,c), m.edge(c,d), m.edge(d,a));
    }
    public static void main(String[] a) {
        Mesh m = new Mesh();
        List<Face> f = FaceBuilder.imprint(m, Plane.GROUND, rect(m,0,0,4,3), Vec3.Z);
        check(f.size()==1 && m.faces.size()==1, "rect makes face");
        check(m.faces.get(0).normal().z > 0.9, "face up");
        // inner rect -> hole
        f = FaceBuilder.imprint(m, Plane.GROUND, rect(m,1,1,2,2), Vec3.Z);
        check(m.faces.size()==2, "inner rect 2 faces: " + m.faces.size());
        int holes=0; for (Face x: m.faces) holes += x.holes.size();
        check(holes==1, "one hole");
        double area=0; for (Face x: m.faces) area += x.area();
        check(Math.abs(area-12)<1e-6, "area kept " + area);
        // line across splits outer
        Edge e = m.edge(new Vec3(3,0,0), new Vec3(3,3,0));
        FaceBuilder.imprint(m, Plane.GROUND, Collections.singletonList(e), Vec3.Z);
        check(m.faces.size()==3, "split by line " + m.faces.size());
        area=0; for (Face x: m.faces) area += x.area();
        check(Math.abs(area-12)<1e-6, "area kept2 " + area);
        // crossing lines over empty space make faces
        Mesh m2 = new Mesh();
        List<Edge> es = new ArrayList<>();
        es.add(m2.edge(new Vec3(0,0,0), new Vec3(10,0,0)));
        es.add(m2.edge(new Vec3(10,0,0), new Vec3(10,10,0)));
        es.add(m2.edge(new Vec3(10,10,0), new Vec3(0,10,0)));
        es.add(m2.edge(new Vec3(0,10,0), new Vec3(0,0,0)));
        es.add(m2.edge(new Vec3(5,-2,0), new Vec3(5,12,0)));
        int n = FaceBuilder.makeAllFaces(m2, es);
        check(n==2, "makeAllFaces crossing " + n);
        // triangulation with hole
        for (Face x : m.faces) { int[] t = x.triangles(); check(t.length>0, "tris " + t.length/3); }
        System.out.println("ALL OK");
    }
}
