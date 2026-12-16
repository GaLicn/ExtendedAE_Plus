#version 150

in vec3 Position;
in vec2 UV0;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec2 uStampScale;

// Position on the sky tangent plane, in units of the shadow radius.
out vec2 vPlane;

void main() {
    vPlane = UV0 * uStampScale;
    gl_Position = ProjMat * ModelViewMat * vec4(Position.xy * uStampScale, Position.z, 1.0);
}
