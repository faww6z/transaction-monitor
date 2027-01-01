CREATE TABLE customers (
    id varchar(64) PRIMARY KEY,
    display_name varchar(100) NOT NULL,
    occupation varchar(100) NOT NULL,
    region varchar(60) NOT NULL,
    review_tier varchar(20) NOT NULL CHECK (review_tier IN ('Standard','Enhanced'))
);

CREATE TABLE accounts (
    id varchar(64) PRIMARY KEY,
    customer_id varchar(64) REFERENCES customers(id),
    opened_on date,
    expected_volume numeric(19,2) CHECK (expected_volume > 0)
);
CREATE INDEX accounts_customer ON accounts(customer_id);

-- Reserved sample identifiers contain a colon, excluded by the public API.
INSERT INTO customers VALUES
 ('C-1001','Avery Brooks','Architect','Ontario','Standard'),
 ('C-1002','Jules Bennett','Retail manager','Alberta','Standard'),
 ('C-1003','Morgan Reed','Consultant','Manitoba','Enhanced'),
 ('C-1004','Riley Chen','Developer','British Columbia','Standard'),
 ('C-1005','Amal Noor','Designer','Ontario','Standard'),
 ('C-1006','Robin Singh','Contractor','Nova Scotia','Enhanced'),
 ('C-1007','Sam Taylor','Accountant','Quebec','Standard'),
 ('C-1008','Reese Patel','Developer','Ontario','Standard'),
 ('C-1009','Cameron Lee','Consultant','Alberta','Standard'),
 ('C-1010','Blair Roy','Shop owner','Quebec','Enhanced'),
 ('C-1011','Alex Clarke','Engineer','Ontario','Standard');

INSERT INTO accounts
SELECT 'LAB:' || (1040 + n), 'C-' || (1001 + n / 2),
       date '2020-02-01' + n * 63, 6000 + n * 1100
FROM generate_series(0,21) AS n;

-- Each previous single-case replay has its own isolated customer.
INSERT INTO customers
SELECT DISTINCT account_id, 'Casey Ellis', 'Designer', 'Ontario', 'Standard'
FROM transactions WHERE account_id LIKE 'SYN-1042:%';

INSERT INTO accounts
SELECT id, id, date '2022-06-01', 3200 FROM customers WHERE id LIKE 'SYN-1042:%';

INSERT INTO accounts(id)
SELECT DISTINCT account_id FROM transactions WHERE account_id IS NOT NULL
ON CONFLICT DO NOTHING;

ALTER TABLE transactions ADD CONSTRAINT transactions_account_fk
    FOREIGN KEY (account_id) REFERENCES accounts(id);
