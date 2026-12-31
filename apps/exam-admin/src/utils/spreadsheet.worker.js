import { readQuestionsFromXlsxBuffer } from './batchImport.js';

globalThis.onmessage = async ({ data: { arrayBuffer, fileName } }) => {
  try {
    const text = await readQuestionsFromXlsxBuffer(arrayBuffer, fileName);
    globalThis.postMessage({ text });
  } catch (error) {
    globalThis.postMessage({ error: error.message || '表格解析失败' });
  }
};
