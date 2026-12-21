package app.perde.vpn.ui.kadife

/**
 * AGSL curtain shader ported 1:1 from docs/design/kadife.html.
 * Top-left origin, y grows downward (matches suv directly without GLSL flip).
 * Kept pure ASCII for reliable Skia/AGSL compilation in unit tests and API 33+.
 */
const val KUMAS_AGSL: String = """
uniform float4 uState0;
uniform float4 uState1;
uniform float4 uState2;
uniform float3 uTint;
uniform float4 uCamera;
uniform float3 uPress;
uniform float4 uHitA[10];
uniform float4 uHitB[10];

const int MAX_HITS = 10;
const float PI = 3.14159265;

float hash21(float2 p) {
  p = fract(p * float2(123.34, 456.21));
  p += dot(p, p + 45.32);
  return fract(p.x * p.y);
}

float vnoise(float2 p) {
  float2 i = floor(p);
  float2 f = fract(p);
  float2 u = f * f * (3.0 - 2.0 * f);
  float a = hash21(i);
  float b = hash21(i + float2(1.0, 0.0));
  float c = hash21(i + float2(0.0, 1.0));
  float d = hash21(i + float2(1.0, 1.0));
  return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

float fbm3(float2 p) {
  float v = 0.0;
  float amp = 0.5;
  float2x2 rot = float2x2(0.80, 0.60, -0.60, 0.80);
  for (int i = 0; i < 3; i++) {
    v += amp * vnoise(p);
    p = rot * p * 2.04 + float2(11.3, 7.1);
    amp *= 0.5;
  }
  return v;
}

float foldRidge(float phase, float sharp) {
  float s = sin(phase);
  return 1.0 - sqrt(s * s + sharp);
}

float foldRidgeDeriv(float phase, float sharp) {
  float s = sin(phase);
  float c = cos(phase);
  return -(s * c) / sqrt(s * s + sharp);
}

float2 hemCurve(float sx, float minSide, float aspect) {
  float coverLag = uState0.z;
  float coverVel = uState0.w;
  float calm = uState1.x;
  float reduced = uState1.y;
  float motionAmt = (1.0 - calm * 0.72) * (1.0 - reduced);
  float t = uState0.x;

  float hemBase = mix(0.14, 1.09, clamp(coverLag, 0.0, 1.05));
  float hemPin = smoothstep(0.0, 0.42, clamp(hemBase, 0.0, 1.2));
  hemBase += uState1.w * hemPin * 0.45;
  float gather = 1.0 - clamp(coverLag, 0.0, 1.0);
  float splay = mix(1.24, 0.84, clamp(hemBase, 0.0, 1.0));
  float freqM = mix(0.95, 1.32, gather);
  float sway = sin(t * 0.52) * 0.011 * motionAmt;

  float zoom = clamp(uCamera.z, 0.65, 1.85);
  float tilt = uCamera.w;
  float mx = (sx - 0.5) * aspect;
  float dragX = uState1.z * aspect * hemPin;
  float tiltScale = 1.0 + tilt * (hemBase - 0.5) * 0.16;
  float fx = ((mx - dragX - uCamera.x * 0.22) / zoom) * tiltScale;
  float dFxDsx = (aspect / zoom) * tiltScale;

  float k1 = splay * freqM * 11.4;
  float k2 = splay * freqM * 18.7;
  float p1 = fx * k1 + 0.52 + sway * (0.45 + 0.55 * hemBase);
  float p2 = fx * k2 - 1.15 - sway * 0.65;

  float w1 = foldRidge(p1, 0.068) - 0.34;
  float w2 = foldRidge(p2, 0.088) - 0.32;
  float amp = 0.022 * (1.0 + 0.45 * gather);

  float bow = -coverVel * 0.042 * cos(clamp(fx * 0.9, -1.5, 1.5)) * (1.0 - reduced);
  float hemY = hemBase + (w1 * 0.72 + w2 * 0.28) * amp + bow;

  float dHemDx = (foldRidgeDeriv(p1, 0.068) * k1 * 0.72 + foldRidgeDeriv(p2, 0.088) * k2 * 0.28) * amp * dFxDsx;
  return float2(hemY, dHemDx);
}

float4 evalHeight(float2 mp, float2 res, float minSide, float aspect) {
  float2 uv = mp * (minSide / res) + float2(0.5, 0.5);
  float t = uState0.x;
  float coverLag = uState0.z;
  float coverVel = uState0.w;
  float calm = uState1.x;
  float reduced = uState1.y;
  float motionAmt = (1.0 - calm * 0.72) * (1.0 - reduced);
  float gather = 1.0 - clamp(coverLag, 0.0, 1.0);
  float zoom = clamp(uCamera.z, 0.65, 1.85);
  float tilt = uCamera.w;

  float pin = smoothstep(0.0, 0.42, clamp(uv.y, 0.0, 1.2));
  float2 dragM = float2(uState1.z * aspect, uState1.w * (res.y / minSide)) * pin;
  float tiltScaleX = 1.0 + tilt * (uv.y - 0.5) * 0.16;
  float2 fp = (mp - dragM - uCamera.xy * 0.22) / zoom;
  fp.x *= tiltScaleX;

  float midArch = sin(clamp(uv.y, 0.0, 1.0) * PI);
  fp.y -= coverVel * 0.11 * midArch * (1.0 - reduced);

  float sway = sin(t * 0.52) * 0.011 * motionAmt;
  float breath = sin(t * 0.34 + fp.x * 1.9) * 0.015 * motionAmt * pin;

  float warpNoise = fbm3(float2(fp.x * 1.32 + 0.7, fp.y * 0.56 - t * 0.024 * motionAmt));
  float warp = (warpNoise - 0.5) * (0.46 + 0.16 * pin);

  float splay = mix(1.24, 0.84, clamp(uv.y, 0.0, 1.0));
  float freqM = mix(0.95, 1.32, gather);
  float depthM = mix(1.0, 1.25, gather) * (0.90 + 0.16 * (1.0 - clamp(uv.y, 0.0, 1.0)));

  float p1 = fp.x * splay * freqM * 11.4 + warp * 1.32 + 0.52 + sway * (0.45 + 0.55 * uv.y);
  float p2 = fp.x * splay * freqM * 18.7 - warp * 1.62 - 1.15 - sway * 0.65 + fp.y * 0.62;
  float p3 = fp.x * splay * freqM * 29.3 + warp * 2.05 + 2.30 - fp.y * 1.02;

  float f1 = foldRidge(p1, 0.055);
  float f2 = foldRidge(p2, 0.076);
  float f3 = foldRidge(p3, 0.115);

  float ampEnv = 0.72 + 0.44 * vnoise(float2(fp.x * 1.15 + 3.4, 1.7));
  float f1W = f1 * 0.64 * ampEnv;
  float f2W = f2 * 0.28 * (0.64 + 0.50 * f1);
  float f3W = f3 * 0.11 * (0.44 + 0.72 * (1.0 - f1));
  float macroFold = (f1W + f2W + f3W) * depthM;

  float pullEnergy = 0.55 + 0.55 * clamp(abs(coverVel) * 2.5 + length(uState1.zw) * 4.5, 0.0, 1.0);
  float d1 = foldRidge(fp.x * 9.8 + fp.y * 7.4 + warp * 2.35, 0.13);
  float d2 = foldRidge(fp.x * 13.6 - fp.y * 9.1 - warp * 1.85 + 1.4, 0.16);
  float valleyMask = 1.0 - clamp(f1, 0.0, 1.0) * 0.55;
  float creases = (d1 * 0.6 + d2 * 0.4) * 0.072 * valleyMask * pullEnergy * (0.42 + 0.58 * pin);

  float topPinch = (1.0 - smoothstep(0.0, 0.20, clamp(uv.y, 0.0, 1.0))) * (f2 * 0.10 + f3 * 0.07);

  float h = macroFold * 0.90 + creases + topPinch + breath;

  float pressStr = uPress.z;
  if (pressStr > 0.001) {
    float2 pressM = (uPress.xy - float2(0.5, 0.5)) * (res / minSide);
    float pd = length(mp - pressM);
    float dent = exp(-pd * pd * 44.0);
    float rimArg = pd - 0.155;
    float rim = exp(-rimArg * rimArg * 58.0) * 0.24;
    h += (-dent * 0.56 + rim) * pressStr * (1.0 - reduced * 0.85);
  }

  float tintEnergy = 0.0;
  float2 hitBase = mp - dragM * 0.55;
  for (int i = 0; i < MAX_HITS; i++) {
    float4 hA = uHitA[i];
    float age = hA.z;
    float power = hA.w;
    if (power > 0.001 && age >= 0.0 && age < 1.75) {
      float4 hB = uHitB[i];
      float hType = hB.x;
      float seed = hB.y;
      float2 hPos = (hA.xy - float2(0.5, 0.5)) * (res / minSide);
      float2 dv = hitBase - hPos;
      dv.y *= 0.91 + 0.06 * sin(seed * 6.28318);
      float r = length(dv);

      float typeScale = (hType > 1.5) ? 0.82 : ((hType > 0.5) ? 1.24 : 1.0);
      float waveSpeed = (hType > 1.5) ? 0.52 : ((hType > 0.5) ? 0.36 : 0.43);
      float waveRadius = age * waveSpeed;

      float domeEnv = exp(-age * 4.4) * smoothstep(0.0, 0.045, age);
      float domeR = (0.085 + age * 0.14) * typeScale;
      float dome = exp(-(r * r) / max(domeR * domeR, 0.0004)) * domeEnv;

      float env = exp(-age * 2.15) * smoothstep(0.0, 0.035, age);
      float width = (0.068 + age * 0.055) * typeScale;
      float lead = r - waveRadius;
      float leadBand = exp(-(lead * lead) / max(width * width, 0.0004));
      float trail = r - max(waveRadius - 0.135 * typeScale, 0.0);
      float trailBand = exp(-(trail * trail) / max(width * width * 1.32, 0.0005)) * 0.34;
      float spatial = 1.0 / (1.0 + r * 2.1);
      float wave = (leadBand - trailBand) * env * spatial;

      float disp = (dome * 1.7 + wave * 1.0) * power * (1.0 - reduced);
      h += disp;

      float crestTint = (dome * 1.2 + leadBand * exp(-age * 3.0) * spatial * 0.95) * power;
      if (reduced > 0.5) {
        float rd2 = max(0.018 * typeScale, 0.0005);
        crestTint = (exp(-(r * r) / rd2) * exp(-age * 2.4) + leadBand * exp(-age * 3.3) * 0.55) * power;
      }
      tintEnergy += crestTint;
    }
  }

  float aoVal = clamp(macroFold * 0.85, 0.0, 1.0);
  return float4(h, aoVal, clamp(tintEnergy, 0.0, 1.6), creases);
}

float3 acesFilm(float3 x) {
  return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0);
}

float ign(float2 p) {
  return fract(52.9829189 * fract(dot(p, float2(0.06711056, 0.00583715))));
}

half4 main(float2 fragCoord) {
  float2 res = uState2.xy;
  float minSide = max(min(res.x, res.y), 1.0);
  float aspect = res.x / minSide;

  float2 suv = float2(fragCoord.x / res.x, fragCoord.y / res.y);
  float2 hem = hemCurve(suv.x, minSide, aspect);
  float hemY = hem.x;
  float dHemDx = hem.y;

  float voidGrad = smoothstep(0.0, 1.0, suv.y);
  float3 voidCol = mix(float3(0.0022, 0.0020, 0.0019), float3(0.0004, 0.0004, 0.0004), voidGrad);
  float vLightDist = length(suv - uState2.zw);
  voidCol += float3(0.0016, 0.0014, 0.0012) * exp(-vLightDist * 2.4);

  float below = suv.y - hemY;
  if (below > 0.0) {
    float shadowSoft = exp(-below * 28.0);
    float shadowWide = exp(-below * 8.5);
    float hemShadow = mix(1.0, 0.08, shadowSoft * 0.85 + shadowWide * 0.15);
    float3 outVoid = voidCol * hemShadow;
    outVoid = pow(max(outVoid, float3(0.00001)), float3(1.0 / 2.2));
    outVoid += (ign(fragCoord) - 0.5) * (1.75 / 255.0);
    return half4(float4(clamp(outVoid, 0.0, 1.0), 1.0));
  }

  float2 mp = (suv - float2(0.5, 0.5)) * (res / minSide);
  float3 surfPos = float3(mp.x * 0.9, -mp.y * 0.9, 0.0);

  float2 lightScreen = uState2.zw;
  float3 keyPos = float3((lightScreen.x - 0.5) * 2.6, (0.5 - lightScreen.y) * 2.2, 0.95);
  float3 LkeyVec = keyPos - surfPos;
  float keyDist = max(length(LkeyVec), 0.001);
  float3 Lkey = LkeyVec / keyDist;
  float keyAtten = 1.0 / (1.0 + 0.085 * keyDist * keyDist);

  float3 Lrim = normalize(float3(0.88, -0.14, 0.34));
  float3 V = normalize(float3(uCamera.w * 0.22 - mp.x * 0.14, mp.y * 0.14 - uCamera.y * 0.1, 1.0));

  float eps = 0.0024;
  float2 lightDir2D = normalize(float2(Lkey.x, -Lkey.y) + float2(0.0001, 0.0));
  float2 lightStep2D = lightDir2D * 0.036;

  float4 sC = evalHeight(mp, res, minSide, aspect);
  float4 sX = evalHeight(mp + float2(eps, 0.0), res, minSide, aspect);
  float4 sY = evalHeight(mp + float2(0.0, eps), res, minSide, aspect);
  float4 sL = evalHeight(mp + lightStep2D, res, minSide, aspect);

  float hScale = 0.105;
  float dhdx = (sX.x - sC.x) / eps;
  float dhdy = -(sY.x - sC.x) / eps;
  float3 N = normalize(float3(-dhdx * hScale, -dhdy * hScale, 1.0));

  float occDiff = clamp((sL.x - sC.x) * 2.15, 0.0, 1.0);
  float selfShadow = 1.0 - occDiff * 0.76;
  float valleyAO = mix(0.16, 1.0, smoothstep(0.05, 0.92, sC.y));
  float topAO = mix(0.42, 1.0, smoothstep(0.0, 0.12, suv.y));
  float ao = valleyAO * topAO;

  float distHem = hemY - suv.y;
  float hemBand = 1.0 - smoothstep(0.0, 0.030, distHem);
  float lipT = clamp(distHem / 0.030, 0.0, 1.0);
  float lipSlope = (lipT < 0.25) ? mix(-0.68, 0.0, lipT / 0.25) : sin((lipT - 0.25) / 0.75 * PI) * 0.28;
  float hcArg = (distHem - 0.030) / 0.0055;
  float hemCrease = exp(-hcArg * hcArg);
  float seamAO = 1.0 - hemCrease * 0.56;
  float hemNormX = -dHemDx * 0.15 * hemBand;
  N = normalize(float3(N.x + hemNormX, N.y + lipSlope * hemBand * 0.78, N.z));

  float stitchPhase = suv.x * aspect * 220.0;
  float dash = smoothstep(0.28, 0.42, abs(fract(stitchPhase) - 0.5));
  float s1Arg = (distHem - 0.011) / 0.0014;
  float s2Arg = (distHem - 0.019) / 0.0013;
  float stitch = (exp(-s1Arg * s1Arg) + exp(-s2Arg * s2Arg) * 0.80) * dash;
  stitch *= smoothstep(280.0, 620.0, minSide);

  float zoom = clamp(uCamera.z, 0.65, 1.85);
  float pin = smoothstep(0.0, 0.42, clamp(suv.y, 0.0, 1.0));
  float2 dragM = float2(uState1.z * aspect, uState1.w * (res.y / minSide)) * pin;
  float2 weaveUV = ((mp - dragM - uCamera.xy * 0.22) / zoom) * 235.0;
  float weaveFade = smoothstep(320.0, 920.0, minSide * zoom);
  float warpThread = sin(weaveUV.x * PI + weaveUV.y * 0.35);
  float weftThread = sin(weaveUV.y * PI - weaveUV.x * 0.20);
  float twill = sin((weaveUV.x + weaveUV.y * 0.5) * PI * 0.5);
  float weaveMicro = (warpThread * 0.55 + weftThread * 0.30 + twill * 0.15) * weaveFade;

  N = normalize(N + float3(warpThread * 0.022, weftThread * 0.018, 0.0) * weaveFade);

  float3 warpDir = normalize(float3(0.06 * sin(mp.y * 3.0) + hemNormX * 0.5, 1.0, 0.0));
  float3 T = normalize(warpDir - N * dot(N, warpDir) + float3(0.0001, 0.0, 0.0));
  float3 B = normalize(cross(N, T));

  float NdotV = clamp(dot(N, V), 0.001, 1.0);
  float NdotL = max(dot(N, Lkey), 0.0);
  float wrapKey = max((dot(N, Lkey) + 0.30) / 1.30, 0.0);
  float wrapRim = max((dot(N, Lrim) + 0.24) / 1.24, 0.0);

  float3 Hkey = normalize(Lkey + V);
  float NdotH = max(dot(N, Hkey), 0.02);
  float ht = dot(Hkey, T);
  float hb = dot(Hkey, B);
  float aT = 0.56 - 0.06 * weaveMicro;
  float aB = 0.17 + 0.03 * weaveMicro;
  float wardExp = -((ht * ht) / (aT * aT) + (hb * hb) / (aB * aB)) / max(NdotH * NdotH, 0.04);
  float wardKey = exp(max(wardExp, -20.0)) / max(4.0 * PI * aT * aB * sqrt(max(NdotL * NdotV, 0.001)), 0.08);
  wardKey *= smoothstep(0.0, 0.22, NdotL);

  float TdotH = clamp(dot(T, Hkey), -1.0, 1.0);
  float sinTH = sqrt(max(1.0 - TdotH * TdotH, 0.0));
  float kkKey = pow(max(sinTH, 0.0001), 18.0) * smoothstep(0.0, 0.25, NdotL);

  float3 Hrim = normalize(Lrim + V);
  float NdotHr = max(dot(N, Hrim), 0.02);
  float htr = dot(Hrim, T);
  float hbr = dot(Hrim, B);
  float rimExp = -((htr * htr) / 0.36 + (hbr * hbr) / 0.045) / max(NdotHr * NdotHr, 0.05);
  float wardRim = exp(max(rimExp, -20.0)) * 0.26 * smoothstep(0.0, 0.30, max(dot(N, Lrim), 0.0));

  float sheen = pow(max(1.0 - NdotV, 0.0001), 3.1);
  float velvetKey = sheen * (0.24 + 0.76 * wrapKey) * ao * selfShadow;
  float velvetRim = sheen * (0.12 + 0.88 * wrapRim) * ao;

  float weaveAlbedo = 1.0 + weaveMicro * 0.14;
  float3 baseColor = mix(float3(0.024, 0.023, 0.027), uTint * 0.075, 0.16) * weaveAlbedo;
  float3 sheenColor = mix(float3(0.11, 0.108, 0.116), uTint * 0.24, 0.22);
  float3 specColor = mix(float3(0.30, 0.29, 0.285), uTint * 0.44, 0.14);
  float3 keyLightCol = float3(1.00, 0.96, 0.91);
  float3 rimLightCol = float3(0.62, 0.67, 0.76);

  float3 col = baseColor * float3(0.09, 0.09, 0.11) * ao;
  col += baseColor * keyLightCol * wrapKey * selfShadow * ao * seamAO * keyAtten * 2.05;
  col += baseColor * rimLightCol * wrapRim * ao * 0.42;

  float crestMask = mix(0.28, 1.0, smoothstep(0.18, 0.90, sC.y));
  col += specColor * keyLightCol * (wardKey * 0.36 + kkKey * 0.085) * selfShadow * crestMask * keyAtten * seamAO;
  col += mix(specColor, rimLightCol, 0.55) * wardRim * ao * 0.42;

  col += sheenColor * keyLightCol * velvetKey * 0.46 * keyAtten;
  col += mix(sheenColor, rimLightCol, 0.50) * velvetRim * 0.30;

  float3 threadCol = mix(float3(0.14, 0.135, 0.13), uTint * 0.26, 0.28);
  col = mix(col, col * 0.55 + threadCol * (0.28 + 0.72 * wrapKey) * keyAtten * ao, stitch * 0.75);

  col += specColor * keyLightCol * hemBand * smoothstep(0.22, 0.95, lipT) * wrapKey * 0.045 * keyAtten;

  float hitTint = sC.z;
  if (hitTint > 0.001) {
    float fiberCatch = 0.45 + 0.55 * sheen + 0.40 * clamp(wardKey * 0.5 + sC.w * 2.5, 0.0, 1.0);
    col += uTint * hitTint * fiberCatch * (0.05 + 0.03 * weaveMicro + 0.30 * wrapKey * wrapKey * selfShadow);
  }

  col *= 1.55;
  float aa = clamp(-below * res.y * 0.55, 0.0, 1.0);
  col = mix(voidCol * 0.18, col, aa);

  col = acesFilm(max(col, float3(0.0)));
  col = pow(max(col, float3(0.00001)), float3(1.0 / 2.2));
  col += (ign(fragCoord) - 0.5) * (1.75 / 255.0);
  return half4(float4(clamp(col, 0.0, 1.0), 1.0));
}
""".trimIndent()
