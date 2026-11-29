import assert from "node:assert/strict";
import {searchViewer, viewerAnnotations, viewerBookmarks, viewerSpread, viewerTarget, viewerUrl} from "../../webMain/resources/pdf-engine/viewer-navigation.mjs";

assert.equal(viewerUrl("javascript:alert(1)"), null);
assert.equal(viewerUrl("https://user@example.com/"), null);
assert.equal(viewerUrl("file:///local"), null);
assert.equal(viewerUrl("https://example.com/page"), "https://example.com/page");
assert.deepEqual(viewerSpread(1, 6, true, true), [1]);
assert.deepEqual(viewerSpread(3, 6, true, true), [2, 3]);
assert.deepEqual(viewerSpread(4, 5, true, false), [3, 4]);
assert.deepEqual(viewerSpread(5, 5, true, false), [5]);

const page = {
    getViewport: () => ({
        width: 500, height: 700,
        transform: [1, 0, 0, -1, 0, 700],
    }),
    streamTextContent: () => new ReadableStream({
        start(controller) {
            controller.enqueue({items: [{str:"Café",width:42,height:12,transform:[1,0,0,1,16,650],hasEOL:true},
                {str:"Café again",width:90,height:12,transform:[1,0,0,1,16,610],hasEOL:true}]});
            controller.close();
        },
    }),
    getAnnotations: async () => [
        {subtype:"Link",unsafeUrl:"javascript:alert(1)",rect:[12,622,58,638]},
        {subtype:"Link",url:"https://example.org/help",rect:[14,626,55,641]},
    ],
};
const doc = {
    numPages: 2, getPage: async () => page, getDestination: async () => [{num:7,gen:0}, "Fit"], getPageIndex: async () => 1,
    getOutline: async () => [{title:"Part",dest:[0,"Fit"],items:[{title:"Section",dest:"nested",items:[]}]}],
};
const signal = new AbortController().signal;
const result = await searchViewer(doc, "CAFE", signal);
assert.equal(result.hits.length,4);
assert.equal(result.hits[0].boxes.length,4);
assert.equal(result.hits[0].boxes[0][0],16/500);
assert.equal(await viewerTarget(doc,"nested"),2);
assert.equal(await viewerTarget(doc,[6,"Fit"]),null);
assert.equal((await viewerBookmarks(doc))[1].depth,1);
const links = await viewerAnnotations(page);
assert.equal(links.length,1);
assert.ok(links[0].box[2]>0);
console.log("Viewer spread, accent search boxes, destinations, and safe link checks passed");
