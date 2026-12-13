const {
    hasAdminCatalogAccess,
} = require('../utils/adminAccess');

async function canUseQuestionAiAnalysis(openid) {
    return hasAdminCatalogAccess(openid);
}

module.exports = {
    canUseQuestionAiAnalysis,
};
