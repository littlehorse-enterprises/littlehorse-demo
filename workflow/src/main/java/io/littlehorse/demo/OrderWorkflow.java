package io.littlehorse.demo;

import io.littlehorse.quarkus.workflow.LHWorkflow;
import io.littlehorse.sdk.common.proto.Comparator;
import io.littlehorse.sdk.wfsdk.LHFormatString;
import io.littlehorse.sdk.wfsdk.UserTaskOutput;
import io.littlehorse.sdk.wfsdk.WfRunVariable;
import io.littlehorse.sdk.wfsdk.WorkflowThread;

@LHWorkflow("process-order")
public class OrderWorkflow {

    // Making the WfRunVariable's a private member variable of the class is VERY optional. It's
    // a convenience thing that I do so that I can use function pointers instead of lambda's and
    // still access the WfRunVariable objects, which allows making the top-level workflow easier
    // to understand.
    private WfRunVariable email;
    private WfRunVariable item;
    private WfRunVariable status;
    private WfRunVariable creditScore;
    private WfRunVariable orderPrice;

    @LHWorkflow(value = "process-order", defaultTaskRetries = "3")
    public void wfLogic(WorkflowThread wf) {
        // Declare ea bunch of variables
        email = wf.declareStr("email").asPublic().required().searchable();
        item = wf.declareStr("item").asPublic().required();
        orderPrice = wf.declareDouble("order-price").asPublic();
        status = wf.declareStr("order-status").searchable();
        creditScore = wf.declareDouble("credit-score");

        status.assign("PROCESSING");

        // Calculate Price
        orderPrice.assign(wf.execute("fetch-price", item));

        // If too big, bring in human approval
        wf.doIf(orderPrice.isGreaterThan(10_000.0), this::creditCheck);

        status.assign("SHIPPING");
        wf.execute("ship-item", email, item);
        wf.waitForEvent("item-arrived").registeredAs(Boolean.class);

        status.assign("DONE");

        wf.execute("send-email", email, "Your Order", "Your order was complated");
    }

    // You can use lambda's or you can use function pointers to fill out if bodies.
    private void creditCheck(WorkflowThread wf) {
        creditScore.assign(wf.execute("fetch-credit-score", email));

        WfRunVariable comments = wf.declareStr("comments");

        wf.doIf(creditScore.isLessThan(500.0), ifBody -> {
            UserTaskOutput result = ifBody.assignUserTask("verify-credit-check", null, "billing-admins")
                    .withNotes(wf.format("User {0} wants to buy item {1} with credit score {2}", email, item, creditScore));

            ifBody.doIf(ifBody.condition(false, Comparator.EQUALS, result.jsonPath("$.isApproved")), subIfBody -> {
                status.assign("REJECTED");

                comments.assign(result.jsonPath("$.comments"));

                LHFormatString emailContent = subIfBody.format("Your ordre was rejected: {0}", comments);
                subIfBody.execute("send-email", email, "Your Order", emailContent);
                subIfBody.fail("insufficient-credit", "User does not have sufficient credit");
            });     
        });
    }
}
