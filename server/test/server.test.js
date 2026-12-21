import assert from "node:assert/strict";
import { test } from "node:test";
import worker from "../src/index.js";

const ask = async (body, init = {}) => {
  const r = await worker.fetch(new Request("https://practice.phonescope.app/graphql", {
    method: "POST", headers: { "Content-Type": "application/json" }, body: typeof body === "string" ? body : JSON.stringify(body), ...init,
  }), {});
  return [r.status, await r.json()];
};

test("orders, profile and recommendations in one answer", async () => {
  const [status, body] = await ask({ query: "query GetOrders($first: Int!) { orders(first: $first) { id title status total items eta } recommendations { id title price } }", variables: { first: 2 } });
  assert.equal(status, 200);
  assert.equal(body.errors, undefined);
  assert.equal(body.data.orders.length, 2);
  assert.equal(body.data.orders[0].status, "ON_THE_WAY");
  assert.equal(body.data.recommendations.length, 3);
  const [, me] = await ask({ query: "{ me { name loyaltyPoints } }" });
  assert.equal(me.data.me.name, "Emily Johnson");
});

test("failures come inside a 200 answer", async () => {
  // A wrong variable type: the request is refused before it runs, so there is no "data" at all
  const place = "mutation PlaceOrder($input: PlaceOrderInput!) { placeOrder(input: $input) { order { id total } pointsEarned } }";
  let [status, body] = await ask({ query: place, variables: { input: { productId: "p-2", quantity: "2" } } });
  assert.equal(status, 200);
  assert.equal(body.data, undefined);
  assert.match(body.errors[0].message, /quantity.*Int cannot represent/);

  [status, body] = await ask({ query: place, variables: { input: { productId: "p-2", quantity: 2, promoCode: "WELCOME" } } });
  assert.deepEqual([status, body.data.placeOrder.order.total, body.data.placeOrder.pointsEarned], [200, 17.98, 17]);

  [, body] = await ask({ query: place, variables: { input: { productId: "p-2", quantity: 2, promoCode: "OLD" } } });
  assert.equal(body.data, null);
  assert.equal(body.errors[0].extensions.code, "PROMO_EXPIRED");

  [, body] = await ask({ query: 'mutation { cancelOrder(id: "1038") { id } }' });
  assert.equal(body.errors[0].extensions.code, "ORDER_ALREADY_DELIVERED");
  [, body] = await ask({ query: "{ orders { nope } }" });
  assert.match(body.errors[0].message, /Cannot query field "nope"/);
});

test("a list of requests, GET and bad requests", async () => {
  let [status, body] = await ask([{ query: "{ me { id } }" }, { query: "{ orders(status: DELIVERED) { id } }" }]);
  assert.equal(status, 200);
  assert.deepEqual(body.map((x) => Object.keys(x.data)), [["me"], ["orders"]]);
  assert.deepEqual(body[1].data.orders, [{ id: "1038" }]);

  const get = await worker.fetch(new Request("https://practice.phonescope.app/graphql?query=" + encodeURIComponent("query One($id: ID!) { order(id: $id) { title } }") + "&variables=" + encodeURIComponent('{"id":"1031"}')), {});
  assert.deepEqual(await get.json(), { data: { order: { title: "Desk lamp" } } });

  assert.equal((await ask("not json"))[0], 400);
  assert.equal((await ask([]))[0], 400);
  [status, body] = await ask({ variables: {} });
  assert.equal(status, 200);
  assert.equal(body.errors[0].extensions.code, "BAD_REQUEST");
  assert.equal((await ask("{}", { method: "PUT" }))[0], 405);
  assert.equal((await worker.fetch(new Request("https://practice.phonescope.app/"), {})).status, 200);
  assert.equal((await worker.fetch(new Request("https://practice.phonescope.app/x"), {})).status, 404);
});

test("the limit answers 429", async () => {
  const env = { LIMIT: { limit: async () => ({ success: false }) } };
  const r = await worker.fetch(new Request("https://practice.phonescope.app/graphql", { method: "POST", body: "{}", headers: { "CF-Connecting-IP": "1.2.3.4" } }), env);
  assert.equal(r.status, 429);
});
