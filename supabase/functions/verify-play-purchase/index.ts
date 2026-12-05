// Coin purchases have been retired. This endpoint intentionally performs no
// authentication, Google Play, or wallet operations and can never grant coins.
Deno.serve((_request) => {
  return Response.json(
    {
      error: "Coin purchases are disabled. Earn coins through rewarded ads only.",
      code: "COIN_PURCHASES_DISABLED",
    },
    { status: 410 },
  );
});
