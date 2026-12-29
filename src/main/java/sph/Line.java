package sph;

/**
 * 直線壁（線分）。
 *
 * <p>直線は ax + by + c = 0 で表し、(a, b) は単位法線ベクトルとする。
 * 端点 node[0] から node[1] への方向を d とすると、法線は
 * (a, b) = (d.y, -d.x) / |d| である。したがって端点の順序を
 * 選ぶことで、法線を壁の外向きにできる。</p>
 */
public class Line {
    public Vector2[] node; // 線分の端点
    // ax + by + c = 0
    public double a;
    public double b;
    public double c;
    public Particle[] wall;

    public Line(Vector2 start, Vector2 end) {
        this.node = new Vector2[] { start.clone(), end.clone() };
        double dx = end.x - start.x;
        double dy = end.y - start.y;
        double length = Math.hypot(dx, dy);
        if (length == 0.0) {
            throw new IllegalArgumentException("Lineの端点が一致しています");
        }
        this.a = dy / length;
        this.b = -dx / length;
        this.c = -(a * start.x + b * start.y);
        this.wall = new Particle[0];
    }

    /** 点から直線までの符号付き距離。(a,b)方向が正。 */
    public double signedDistance(Vector2 point) {
        return a * point.x + b * point.y + c;
    }

    public double length() {
        return Math.hypot(node[1].x - node[0].x, node[1].y - node[0].y);
    }
}
