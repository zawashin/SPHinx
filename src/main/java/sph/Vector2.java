package sph;

import java.io.Serializable;

/** 2次元ベクトル。 */
public class Vector2 implements Cloneable, Serializable {
    private static final long serialVersionUID = 1L;

    public double x;
    public double y;

    public Vector2() {
        this(0.0, 0.0);
    }

    public Vector2(double x, double y) {
        this.x = x;
        this.y = y;
    }

    public Vector2(Vector2 other) {
        this(other.x, other.y);
    }

    public void set(double x, double y) {
        this.x = x;
        this.y = y;
    }

    public double length() {
        return Math.hypot(x, y);
    }

    public double lengthSquared() {
        return x * x + y * y;
    }

    public double dot(Vector2 other) {
        return x * other.x + y * other.y;
    }

    @Override
    public Vector2 clone() {
        try {
            return (Vector2) super.clone();
        } catch (CloneNotSupportedException e) {
            // Cloneableを実装しているため通常は到達しない。
            throw new AssertionError(e);
        }
    }

    @Override
    public String toString() {
        return "(" + x + ", " + y + ")";
    }
}
