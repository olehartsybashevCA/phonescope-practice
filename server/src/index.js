// The GraphQL server of the Phonescope Practice apps: a small shop with orders, a profile and recommendations.
//   POST /graphql   {"query": "...", "variables": {...}, "operationName": "..."}, or a list of those
//   GET  /graphql?query=...&variables=...
// It keeps nothing: every visitor sees the same orders, and a placed order is answered but not saved.
// As GraphQL servers do, it reports failures inside a 200 answer, in "errors".

import { buildSchema, GraphQLError, graphql } from "graphql";

const MAX_BODY = 100_000;
const MAX_BATCH = 10;

const schema = buildSchema(`
  type Query {
    "The signed-in customer"
    me: User!
    "The customer's orders, newest first"
    orders(first: Int = 20, status: OrderStatus): [Order!]!
    order(id: ID!): Order
    "May be null when the recommendation service is down: the rest of the answer still arrives"
    recommendations: [Product!]
  }

  type Mutation {
    placeOrder(input: PlaceOrderInput!): PlaceOrderPayload!
    cancelOrder(id: ID!): Order!
  }

  type User {
    id: ID!
    name: String!
    email: String!
    loyaltyPoints: Int
  }

  type Order {
    id: ID!
    title: String!
    status: OrderStatus!
    total: Float!
    items: Int!
    "Empty when there is nothing to wait for"
    eta: String
  }

  type Product {
    id: ID!
    title: String!
    price: Float!
  }

  input PlaceOrderInput {
    productId: ID!
    quantity: Int!
    promoCode: String
  }

  type PlaceOrderPayload {
    order: Order!
    pointsEarned: Int!
  }

  enum OrderStatus {
    NEW
    ON_THE_WAY
    DELIVERED
    CANCELLED
  }
`);

const ORDERS = [
  { id: "1042", title: "Wireless earbuds, phone case", status: "ON_THE_WAY", total: 48.9, items: 2, eta: "Today, 18:00–20:00" },
  { id: "1038", title: "Coffee beans 1 kg", status: "DELIVERED", total: 21.5, items: 1, eta: null },
  { id: "1031", title: "Desk lamp", status: "CANCELLED", total: 34.0, items: 1, eta: null },
];

const PRODUCTS = [
  { id: "p-1", title: "Phone stand", price: 12.5 },
  { id: "p-2", title: "USB-C cable 2 m", price: 9.99 },
  { id: "p-3", title: "Travel mug", price: 18.0 },
];

const fail = (message, code) => new GraphQLError(message, { extensions: { code } });

const root = {
  me: () => ({ id: "u-7", name: "Emily Johnson", email: "emily.johnson@example.com", loyaltyPoints: 320 }),
  orders: ({ first, status }) => {
    if (first < 0 || first > 100) throw fail("first must be between 0 and 100", "BAD_USER_INPUT");
    return ORDERS.filter((o) => !status || o.status === status).slice(0, first);
  },
  order: ({ id }) => ORDERS.find((o) => o.id === id) ?? null,
  recommendations: () => PRODUCTS,
  placeOrder: ({ input }) => {
    const product = PRODUCTS.find((p) => p.id === input.productId);
    if (!product) throw fail(`No product with id ${input.productId}`, "NOT_FOUND");
    if (input.quantity < 1 || input.quantity > 99) throw fail("quantity must be between 1 and 99", "BAD_USER_INPUT");
    if (input.promoCode && input.promoCode !== "WELCOME") throw fail("This promo code has expired", "PROMO_EXPIRED");
    const total = Math.round(product.price * input.quantity * (input.promoCode ? 0.9 : 1) * 100) / 100;
    return {
      order: { id: String(2000 + Math.floor(Math.random() * 8000)), title: product.title, status: "NEW", total, items: input.quantity, eta: "Tomorrow" },
      pointsEarned: Math.floor(total),
    };
  },
  cancelOrder: ({ id }) => {
    const order = ORDERS.find((o) => o.id === id);
    if (!order) throw fail(`No order with id ${id}`, "NOT_FOUND");
    if (order.status === "DELIVERED") throw fail("A delivered order can't be cancelled", "ORDER_ALREADY_DELIVERED");
    return { ...order, status: "CANCELLED", eta: null };
  },
};

const HELP = `Phonescope Practice: the GraphQL server of the practice apps.

POST /graphql with {"query": "{ orders { id title status } }"}

Apps and tasks: https://phonescope.app/learn/practice-app
Source: https://github.com/olehartsybashevCA/phonescope-practice
`;

function json(data, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store" },
  });
}

const problem = (message, status) => json({ errors: [{ message, extensions: { code: "BAD_REQUEST" } }] }, status);

async function run(one) {
  if (one === null || typeof one !== "object" || typeof one.query !== "string") {
    return { errors: [{ message: 'A request needs a "query" with the GraphQL text', extensions: { code: "BAD_REQUEST" } }] };
  }
  const variables = one.variables !== null && typeof one.variables === "object" ? one.variables : undefined;
  const operationName = typeof one.operationName === "string" ? one.operationName : undefined;
  return graphql({ schema, source: one.query, rootValue: root, variableValues: variables, operationName });
}

function parse(text) {
  try {
    return text ? JSON.parse(text) : undefined;
  } catch {
    return undefined;
  }
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (url.pathname !== "/graphql") {
      return new Response(HELP, { status: url.pathname === "/" ? 200 : 404, headers: { "Content-Type": "text/plain; charset=utf-8" } });
    }
    const ip = request.headers.get("CF-Connecting-IP") || "";
    if (env?.LIMIT && ip && !(await env.LIMIT.limit({ key: ip })).success) return problem("Too many requests, wait a minute", 429);

    if (request.method === "GET") {
      if (!url.searchParams.has("query")) return problem('Add ?query= with the GraphQL text, or send a POST', 400);
      return json(await run({
        query: url.searchParams.get("query"),
        variables: parse(url.searchParams.get("variables")),
        operationName: url.searchParams.get("operationName") ?? undefined,
      }));
    }
    if (request.method !== "POST") return problem("Only GET and POST", 405);
    const text = await request.text();
    if (text.length > MAX_BODY) return problem("The request is too large", 413);
    const body = parse(text);
    if (body === undefined) return problem("The body must be JSON", 400);
    if (Array.isArray(body)) {
      if (!body.length || body.length > MAX_BATCH) return problem(`A list may hold 1 to ${MAX_BATCH} requests`, 400);
      return json(await Promise.all(body.map(run)));
    }
    return json(await run(body));
  },
};
