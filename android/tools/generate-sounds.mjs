import { mkdirSync, writeFileSync } from 'node:fs';

const rate = 24000;
const seconds = 24;
const count = rate * seconds;
const overlap = Math.floor(rate / 4);
const directory = new URL('../app/src/main/assets/sounds/', import.meta.url);
mkdirSync(directory, { recursive: true });

const voices = ['white', 'pink', 'brown', 'rain', 'wave', 'fan'];
for (const [index, voice] of voices.entries()) {
    let seed = 0x51a3c7 + index;
    const noise = () => {
        seed ^= seed << 13;
        seed ^= seed >>> 17;
        seed ^= seed << 5;
        return (seed >>> 0) / 2147483648 - 1;
    };
    const raw = new Float64Array(count + overlap);
    let brown = 0;
    let slow = 0;
    let high = 0;
    let pink0 = 0;
    let pink1 = 0;
    let pink2 = 0;
    for (let frame = 0; frame < raw.length; frame++) {
        const t = frame / rate;
        const w = noise();
        brown += 0.015 * (w - brown);
        slow += 0.003 * (w - slow);
        high += 0.36 * (w - high);
        pink0 = 0.996 * pink0 + 0.055 * w;
        pink1 = 0.963 * pink1 + 0.165 * w;
        pink2 = 0.57 * pink2 + 0.58 * w;
        const pink = (pink0 + pink1 + pink2 + 0.18 * w) / 3;
        const tide = 0.54 + 0.29 * Math.sin(2 * Math.PI * t / 6) + 0.13 * Math.sin(2 * Math.PI * t / 12);
        switch (voice) {
            case 'white': raw[frame] = w; break;
            case 'pink': raw[frame] = pink; break;
            case 'brown': raw[frame] = brown; break;
            case 'rain': raw[frame] = (high - brown) * (0.75 + 0.2 * Math.sin(2 * Math.PI * t / 8)) + 0.25 * pink; break;
            case 'wave': raw[frame] = (4 * slow + 0.55 * brown + 0.35 * pink) * tide; break;
            case 'fan': raw[frame] = brown + 0.55 * pink + 0.04 * Math.sin(2 * Math.PI * 96 * t); break;
        }
    }

    for (let frame = 0; frame < overlap; frame++) {
        const angle = Math.PI * frame / (2 * (overlap - 1));
        raw[frame] = raw[count + frame] * Math.cos(angle) + raw[frame] * Math.sin(angle);
    }
    const samples = raw.subarray(0, count);
    const rms = Math.sqrt(samples.reduce((sum, value) => sum + value * value, 0) / count);
    const gain = 0.078 / rms;
    const wav = Buffer.alloc(44 + count * 2);
    wav.write('RIFF', 0);
    wav.writeUInt32LE(wav.length - 8, 4);
    wav.write('WAVEfmt ', 8);
    wav.writeUInt32LE(16, 16);
    wav.writeUInt16LE(1, 20);
    wav.writeUInt16LE(1, 22);
    wav.writeUInt32LE(rate, 24);
    wav.writeUInt32LE(rate * 2, 28);
    wav.writeUInt16LE(2, 32);
    wav.writeUInt16LE(16, 34);
    wav.write('data', 36);
    wav.writeUInt32LE(count * 2, 40);
    samples.forEach((value, frame) => {
        wav.writeInt16LE(Math.round(Math.max(-0.88, Math.min(0.88, value * gain)) * 32767), 44 + frame * 2);
    });
    writeFileSync(new URL(`${voice}.wav`, directory), wav);
}
