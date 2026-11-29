# OCR assets

- Tesseract.js 6.0.1 client and browser worker from the [npm distribution](https://www.npmjs.com/package/tesseract.js/v/6.0.1). Apache 2.0 license in `TESSERACT-JS-LICENSE` and bundle notices alongside the files.
- Tesseract.js Core 6.0.0 LSTM WebAssembly wrapper from the [npm distribution](https://www.npmjs.com/package/tesseract.js-core/v/6.0.0). Apache 2.0 license in `LICENSE`.
- English and Spanish models from [tessdata_fast 4.1.0](https://github.com/tesseract-ocr/tessdata_fast/tree/4.1.0). Compressed with `gzip -n` for local loading. Apache 2.0 license in `TESSDATA-LICENSE`.

All runtime URLs point to these same-origin assets. The production offline asset manifest includes the worker, core, and both models.
