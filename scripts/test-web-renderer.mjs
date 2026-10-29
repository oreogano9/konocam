import assert from 'node:assert/strict';
import crypto from 'node:crypto';
import fs from 'node:fs';
import * as renderer from '../web/webRenderer.js';

const {shaderHashes} = JSON.parse(fs.readFileSync(new URL('./fixtures/refactor-contract.json', import.meta.url), 'utf8'));
for (const [name, hash] of Object.entries(shaderHashes)) assert.equal(crypto.createHash('sha256').update(renderer[name]).digest('hex'), hash, `${name}: shader bytes unchanged`);
function mockGl(shaderOk = true, linkOk = true) {
  const deletedShaders = [], deletedPrograms = [], buffers = [], attributes = [];
  return {
    VERTEX_SHADER: 1, FRAGMENT_SHADER: 2, COMPILE_STATUS: 3, LINK_STATUS: 4,
    ARRAY_BUFFER: 5, STATIC_DRAW: 6, FLOAT: 7,
    deletedShaders, deletedPrograms, buffers, attributes,
    createShader: type => ({type}), shaderSource() {}, compileShader() {},
    getShaderParameter: () => shaderOk, getShaderInfoLog: () => 'shader failed',
    deleteShader: shader => deletedShaders.push(shader),
    createProgram: () => ({}), attachShader() {}, linkProgram() {},
    getProgramParameter: () => linkOk, getProgramInfoLog: () => 'link failed',
    deleteProgram: program => deletedPrograms.push(program),
    createVertexArray: () => ({}), createBuffer: () => ({}),
    getAttribLocation(program, name) {attributes.push({program, name}); return attributes.length - 1;},
    bindVertexArray() {}, bindBuffer() {}, bufferData(target, data) {buffers.push([...data]);},
    enableVertexAttribArray() {}, vertexAttribPointer() {},
  };
}
const gl = mockGl();
const program = renderer.createProgram(gl, renderer.vertexShaderSource, renderer.lookupFragmentShaderSource);
assert.equal(gl.deletedShaders.length, 2);
const geometry = renderer.initializeGeometry(gl, program);
assert.ok(geometry.vao && geometry.positionBuffer && geometry.texCoordBuffer);
assert.deepEqual(gl.attributes.map(value => value.program), [program, program]);
assert.deepEqual(gl.buffers, [[-1,-1,1,-1,-1,1,-1,1,1,-1,1,1], [0,1,1,1,0,0,0,0,1,1,1,0]]);
const badShader = mockGl(false);
assert.throws(() => renderer.createShader(badShader, 1, 'bad'), /shader failed/);
assert.equal(badShader.deletedShaders.length, 1);
const badProgram = mockGl(true, false);
assert.throws(() => renderer.createProgram(badProgram, 'vertex', 'fragment'), /link failed/);
assert.equal(badProgram.deletedPrograms.length, 1);
console.log('Web renderer passed: unchanged shader bytes, buffer geometry, explicit context and compile/link error cleanup.');
